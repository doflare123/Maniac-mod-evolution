import test from 'node:test';
import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { EventEmitter } from 'node:events';
import { createHandler } from '../receiver.mjs';
import { verifySchema } from '../database.mjs';

const token='x'.repeat(64);
async function request(handler,{auth=token,body='{}',method='POST',url='/v1/matches',extra={}}={}) {
  const req=Object.assign(new EventEmitter(),{headers:{authorization:auth===null?undefined:'Bearer '+auth,'content-type':'application/json',...extra},
    method,url,resume(){},destroy(){},async *[Symbol.asyncIterator](){yield Buffer.from(body);}});
  const res=Object.assign(new EventEmitter(),{writeHead(status){this.status=this.statusCode=status;},
    end(body){this.body=JSON.parse(body);this.writableEnded=true;this.emit('finish');}});
  await handler(req,res); return res;
}
test('receiver rejects unauthenticated requests before touching DB',async()=> {
  const handler=createHandler({getConnection(){throw new Error('must not connect');}},{community:token});
  assert.equal((await request(handler,{auth:null})).status,401);
  assert.equal((await request(handler,{auth:'wrong'})).status,401);
});
test('receiver enforces schema, body size, media type and rate limit',async()=> {
  const handler=createHandler({}, {community:token});
  assert.equal((await request(handler)).status,422);
  assert.equal((await request(handler,{body:'{'})).status,400);
  assert.equal((await request(handler,{extra:{'content-length':600000}})).status,413);
  assert.equal((await request(handler,{extra:{'content-type':'text/plain'}})).status,415);
  let last;
  for(let i=0;i<31;i++) last=await request(handler);
  assert.equal(last.status,429);
});
test('only authenticated health endpoint reports DB availability',async()=> {
  const handler=createHandler({query:async()=>[]},{community:token});
  assert.equal((await request(handler,{method:'GET',url:'/v1/health'})).status,200);
  assert.equal((await request(handler,{method:'GET',url:'/anything'})).status,404);
});

test('receiver startup checks schema 3 without applying migrations',async()=> {
  const query=async sql=>{
    assert.equal(sql,'SELECT version FROM mr_stats_schema WHERE version=3');
    return [[{version:3}]];
  };
  await verifySchema({query});
  await assert.rejects(verifySchema({query:async()=>[[]]}),/version 3 is required/);
});

test('the same schema 3 player insert saves both old and 1.3 packets',async()=> {
  const stored=[];
  const conn={
    async beginTransaction(){},
    async commit(){},
    async rollback(){},
    release(){},
    async execute(sql,values){
      if (sql.includes('INSERT INTO mr_stats_matches')) return [{insertId:1}];
      if (sql.includes('SELECT id FROM mr_stats_catalog')) return [[{id:1}]];
      if (sql.includes('INSERT INTO mr_stats_players')) {
        assert.doesNotMatch(sql,/stamina_metrics/);
        assert.equal(values.length,12);
        stored.push(JSON.parse(values[8]));
      }
      return [[]];
    }
  };
  const handler=createHandler({getConnection:async()=>conn},{community:token});
  const player={key:'p1',team:'survivor',lateJoin:false,disconnected:false,
    start:{classCode:'alchemist',classScoreboardId:6,perks:[]},end:{},metrics:{deaths:1},vanillaDelta:{},
    damageTypes:{},itemsUsed:{},perkCounters:{}};
  const legacy={schemaVersion:2,matchId:randomUUID(),sessionId:randomUUID(),modVersion:'1.0-SNAPSHOT',
    startedAt:'2026-12-07T12:00:00Z',endedAt:'2026-12-07T12:02:00Z',durationSeconds:120,durationTicks:2400,
    winner:0,survivorsCount:1,maniacsCount:0,computersCharged:0,droppedEvents:0,endReason:'result_reported',
    eligibleForBalance:false,qualityFlags:[],map:{code:'unknown_0'},settings:{},endSettings:{},
    performance:{},catalog:[],players:[player],events:[]};
  const stamina={movement:{tracked_ticks:100,points_sum:20000,sprint_ticks:1,sprint_spent_points:2,
    stationary_recovered_points:1,moving_recovered_points:0,depletions:0,jumps:1,jump_spent_points:100,
    dashes:1,dash_spent_points:200,dash_ticks:6,attacks_dodged:1}};
  const current={...legacy,matchId:randomUUID(),modVersion:'1.3',players:[{...player,stamina}]};
  assert.equal((await request(handler,{body:JSON.stringify(legacy)})).status,201);
  assert.equal((await request(handler,{body:JSON.stringify(current)})).status,201);
  assert.deepEqual(stored,[{deaths:1},{deaths:1,stamina}]);
});
