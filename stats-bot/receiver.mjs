import { createServer } from 'node:https';
import { readFile } from 'node:fs/promises';
import { timingSafeEqual } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import mysql from 'mysql2/promise';
import { InputError, validatePacket } from './validation.mjs';
import { storeMatch, verifySchema } from './database.mjs';

const MAX_BYTES=512*1024, MAX_ACTIVE=2;
let started;
let requestSequence=0;
function logEvent(event,details={}) {
  console.log('[ManiacrevStats]',JSON.stringify({time:new Date().toISOString(),event,...details}));
}
function errorInfo(error) {
  // Error messages, SQL, headers and payloads can contain secrets.
  return {name:String(error?.name??'Error').slice(0,80),code:String(error?.code??'unknown').slice(0,80)};
}
function authenticate(header,tokens) {
  if (typeof header!=='string' || !header.startsWith('Bearer ') || header.length>256) return null;
  const supplied=Buffer.from(header.slice(7));
  for (const [sender,token] of Object.entries(tokens)) {
    const expected=Buffer.from(token);
    if (supplied.length===expected.length && timingSafeEqual(supplied,expected)) return sender;
  }
  return null;
}
export function createHandler(pool,tokens) {
  let active=0;
  const rates=new Map();
  return async (req,res) => {
    const requestId=++requestSequence;
    const begin=Date.now();
    let receivedBytes=0, completed=false;
    const route=req.url==='/v1/health' ? '/v1/health' : req.url==='/v1/matches' ? '/v1/matches' : 'other';
    logEvent('request_received',{requestId,route,method:['GET','POST'].includes(req.method)?req.method:'other'});
    res.once('finish',()=>{
      completed=true;
      logEvent('request_completed',{requestId,route,status:res.statusCode,receivedBytes,durationMs:Date.now()-begin});
    });
    res.once('close',()=>{
      if (!completed) logEvent('request_closed_before_response',{requestId,route,receivedBytes,durationMs:Date.now()-begin});
    });
    req.once('error',error=>logEvent('request_stream_error',{requestId,...errorInfo(error)}));
    const reply=(status,data)=> {
      if (res.destroyed || res.writableEnded) return;
      res.writeHead(status,{'Content-Type':'application/json','Cache-Control':'no-store','Connection':'close'});
      res.end(JSON.stringify(data));
    };
    const sender=authenticate(req.headers.authorization,tokens);
    if (!sender) { req.resume(); reply(401,{error:'unauthorized'}); return; }
    if (req.method==='GET' && req.url==='/v1/health') {
      try { await pool.query('SELECT 1'); reply(200,{ok:true,schemaVersion:2}); }
      catch (error) { logEvent('health_database_failed',{requestId,...errorInfo(error)}); reply(503,{error:'database unavailable'}); }
      return;
    }
    if (req.method!=='POST' || req.url!=='/v1/matches') { req.resume(); reply(404,{error:'not found'}); return; }
    if (req.headers['content-type']?.split(';')[0].trim()!=='application/json' || req.headers['content-encoding']) {
      req.resume(); reply(415,{error:'application/json required'}); return;
    }
    const now=Date.now();
    let rate=rates.get(sender);
    if (!rate || now-rate.start>=60000) { rate={start:now,count:0}; rates.set(sender,rate); }
    if (++rate.count>30 || active>=MAX_ACTIVE) { req.resume(); reply(429,{error:'retry later'}); return; }
    if (Number(req.headers['content-length'])>MAX_BYTES) { req.resume(); reply(413,{error:'packet too large'}); return; }
    active++;
    try {
      const chunks=[]; let bytes=0;
      for await (const chunk of req) {
        bytes+=chunk.length;
        receivedBytes=bytes;
        if (bytes>MAX_BYTES) { reply(413,{error:'packet too large'}); req.destroy(); return; }
        chunks.push(chunk);
      }
      const body=Buffer.concat(chunks);
      let p;
      try { p=JSON.parse(body.toString('utf8')); } catch { throw new InputError('invalid JSON',400); }
      const validated=validatePacket(p);
      const result=await storeMatch(pool,validated,sender,body);
      logEvent('match_stored',{requestId,duplicate:Boolean(result.duplicate),receivedBytes});
      reply(result.duplicate ? 200 : 201,result);
    } catch (e) {
      if (e instanceof InputError) {
        logEvent('packet_rejected',{requestId,status:e.status,...errorInfo(e)});
        reply(e.status,{error:e.message});
      } else {
        logEvent('store_failed',{requestId,...errorInfo(e)});
        reply(503,{error:'storage unavailable'});
      }
    } finally { active--; }
  };
}

async function start() {
  logEvent('startup_begin');
  const configPath=process.env.MANIACREV_STATS_CONFIG || fileURLToPath(new URL('./private.json',import.meta.url));
  const config=JSON.parse(await readFile(configPath,'utf8'));
  if (!config.enabled) { logEvent('receiver_disabled'); return null; }
  logEvent('config_loaded',{port:config.port??25912,tokenCount:Object.keys(config.tokens??{}).length});
  if (!config.tokens || Object.keys(config.tokens).length===0 || Object.entries(config.tokens).some(([sender,token])=> !/^[a-z0-9_-]{1,64}$/.test(sender) || typeof token!=='string' || token.length<32 || token.length>200)) throw new Error('Invalid ingest tokens');
  const pool=mysql.createPool({...config.database,waitForConnections:true,connectionLimit:2,queueLimit:4,connectTimeout:5000,
    enableKeepAlive:true,multipleStatements:false,timezone:'Z',charset:'utf8mb4'});
  let stage='database_schema_check';
  try {
    logEvent('database_schema_check_begin');
    await verifySchema(pool);
    logEvent('database_schema_check_ready');
    stage='tls_certificate_load';
    logEvent('tls_certificate_load_begin');
    const server=createServer({key:await readFile(new URL('./receiver-key.pem',import.meta.url)),
      cert:await readFile(new URL('./receiver-cert.pem',import.meta.url)),minVersion:'TLSv1.2'},createHandler(pool,config.tokens));
    logEvent('tls_certificate_load_ready');
    server.on('tlsClientError',error=>logEvent('tls_client_error',errorInfo(error)));
    stage='https_listen';
    logEvent('https_listen_begin',{host:'0.0.0.0',port:config.port??25912});
    server.requestTimeout=15000; server.headersTimeout=10000; server.keepAliveTimeout=1000;
    server.maxConnections=16; server.setTimeout(15000,socket=>socket.destroy());
    await new Promise((resolve,reject)=> {
      server.once('error',reject); server.listen(config.port??25912,'0.0.0.0',resolve);
    });
    server.on('error',e=>logEvent('listener_error',errorInfo(e)));
    server.on('close',()=>logEvent('listener_closed'));
    console.log('[ManiacrevStats] HTTPS receiver ready; schema 2; port',config.port??25912);
    return {server,pool,close:async()=>{ await new Promise(resolve=>server.close(resolve)); await pool.end(); }};
  } catch(e) { logEvent('startup_stage_failed',{stage,...errorInfo(e)}); await pool.end(); throw e; }
}
export function startStatsReceiver() {
  // Never prevent Markov's Telegram polling when the database/receiver is unavailable.
  if (!started) started=start().catch(e=> {
    logEvent('receiver_startup_failed',errorInfo(e));
    started=null; return null;
  });
  return started;
}
