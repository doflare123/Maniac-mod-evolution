package org.example.maniacrevolution.network;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import org.example.maniacrevolution.Maniacrev;
import org.example.maniacrevolution.downed.DownedHudPacket;
import org.example.maniacrevolution.downed.DownedPosePacket;
import org.example.maniacrevolution.network.packets.*;
import org.example.maniacrevolution.network.packets.MapVotingPacket;
import org.example.maniacrevolution.network.packets.MapVotingResultPacket;
import org.example.maniacrevolution.network.packets.PlayerVotePacket;
import org.example.maniacrevolution.network.packets.OpenVotingMenuPacket;
import org.example.maniacrevolution.network.packets.OpenSettingsMenuPacket;
import org.example.maniacrevolution.network.packets.SyncSettingsPacket;
import org.example.maniacrevolution.network.packets.UpdateSettingsPacket;
import org.example.maniacrevolution.network.packets.GiveSettingsToAllPacket;

public class ModNetworking {
    private static final String PROTOCOL_VERSION = "41";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(Maniacrev.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static int packetId = 0;

    public static void register() {
        CHANNEL.messageBuilder(SyringeAnimationPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyringeAnimationPacket::encode).decoder(SyringeAnimationPacket::decode)
                .consumerMainThread(SyringeAnimationPacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.engineer.EngineerActionPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(org.example.maniacrevolution.engineer.EngineerActionPacket::encode).decoder(org.example.maniacrevolution.engineer.EngineerActionPacket::decode)
                .consumerMainThread(org.example.maniacrevolution.engineer.EngineerActionPacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.engineer.EngineerStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(org.example.maniacrevolution.engineer.EngineerStatePacket::encode).decoder(org.example.maniacrevolution.engineer.EngineerStatePacket::decode)
                .consumerMainThread(org.example.maniacrevolution.engineer.EngineerStatePacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.forester.ForesterWorkPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(org.example.maniacrevolution.forester.ForesterWorkPacket::encode)
                .decoder(org.example.maniacrevolution.forester.ForesterWorkPacket::decode)
                .consumerMainThread(org.example.maniacrevolution.forester.ForesterWorkPacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.forester.ForesterStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(org.example.maniacrevolution.forester.ForesterStatePacket::encode)
                .decoder(org.example.maniacrevolution.forester.ForesterStatePacket::decode)
                .consumerMainThread(org.example.maniacrevolution.forester.ForesterStatePacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.forester.ForesterInputPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(org.example.maniacrevolution.forester.ForesterInputPacket::encode)
                .decoder(org.example.maniacrevolution.forester.ForesterInputPacket::decode)
                .consumerMainThread(org.example.maniacrevolution.forester.ForesterInputPacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.helsing.HelsingStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(org.example.maniacrevolution.helsing.HelsingStatePacket::encode)
                .decoder(org.example.maniacrevolution.helsing.HelsingStatePacket::decode)
                .consumerMainThread(org.example.maniacrevolution.helsing.HelsingStatePacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.helsing.SelectHelsingBoltPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(org.example.maniacrevolution.helsing.SelectHelsingBoltPacket::encode)
                .decoder(org.example.maniacrevolution.helsing.SelectHelsingBoltPacket::decode)
                .consumerMainThread(org.example.maniacrevolution.helsing.SelectHelsingBoltPacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.techies.TechiesPosePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(org.example.maniacrevolution.techies.TechiesPosePacket::encode)
                .decoder(org.example.maniacrevolution.techies.TechiesPosePacket::decode)
                .consumerMainThread(org.example.maniacrevolution.techies.TechiesPosePacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.techies.TechiesActionPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(org.example.maniacrevolution.techies.TechiesActionPacket::encode)
                .decoder(org.example.maniacrevolution.techies.TechiesActionPacket::decode)
                .consumerMainThread(org.example.maniacrevolution.techies.TechiesActionPacket::handle).add();
        CHANNEL.messageBuilder(org.example.maniacrevolution.techies.TechiesStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(org.example.maniacrevolution.techies.TechiesStatePacket::encode)
                .decoder(org.example.maniacrevolution.techies.TechiesStatePacket::decode)
                .consumerMainThread(org.example.maniacrevolution.techies.TechiesStatePacket::handle).add();
        // Server -> Client
        CHANNEL.messageBuilder(SyncPlayerDataPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncPlayerDataPacket::encode)
                .decoder(SyncPlayerDataPacket::decode)
                .consumerMainThread(SyncPlayerDataPacket::handle)
                .add();

        CHANNEL.messageBuilder(GameStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(GameStatePacket::encode)
                .decoder(GameStatePacket::decode)
                .consumerMainThread(GameStatePacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenGuiPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenGuiPacket::encode)
                .decoder(OpenGuiPacket::decode)
                .consumerMainThread(OpenGuiPacket::handle)
                .add();

        CHANNEL.messageBuilder(ClosePerkScreenPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ClosePerkScreenPacket::encode)
                .decoder(ClosePerkScreenPacket::decode)
                .consumerMainThread(ClosePerkScreenPacket::handle)
                .add();

        CHANNEL.messageBuilder(StartQTEPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StartQTEPacket::encode)
                .decoder(StartQTEPacket::decode)
                .consumerMainThread(StartQTEPacket::handle)
                .add();

        CHANNEL.messageBuilder(StopQTEPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StopQTEPacket::encode)
                .decoder(StopQTEPacket::decode)
                .consumerMainThread(StopQTEPacket::handle)
                .add();

        CHANNEL.messageBuilder(FearDirectionPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(FearDirectionPacket::encode)
                .decoder(FearDirectionPacket::decode)
                .consumerMainThread(FearDirectionPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncPlayerCosmeticsPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncPlayerCosmeticsPacket::encode)
                .decoder(SyncPlayerCosmeticsPacket::decode)
                .consumerMainThread(SyncPlayerCosmeticsPacket::handle)
                .add();

        CHANNEL.messageBuilder(WallhackGlowPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WallhackGlowPacket::encode)
                .decoder(WallhackGlowPacket::decode)
                .consumerMainThread(WallhackGlowPacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenCoinFlipAnimationPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenCoinFlipAnimationPacket::encode)
                .decoder(OpenCoinFlipAnimationPacket::decode)
                .consumerMainThread(OpenCoinFlipAnimationPacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenSlotMachinePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenSlotMachinePacket::encode)
                .decoder(OpenSlotMachinePacket::decode)
                .consumerMainThread(OpenSlotMachinePacket::handle)
                .add();

        // Client -> Server
        CHANNEL.messageBuilder(ActivatePerkPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ActivatePerkPacket::encode)
                .decoder(ActivatePerkPacket::decode)
                .consumerMainThread(ActivatePerkPacket::handle)
                .add();

        CHANNEL.messageBuilder(SwitchPerkPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SwitchPerkPacket::encode)
                .decoder(SwitchPerkPacket::decode)
                .consumerMainThread(SwitchPerkPacket::handle)
                .add();

        CHANNEL.messageBuilder(SelectPerkPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SelectPerkPacket::encode)
                .decoder(SelectPerkPacket::decode)
                .consumerMainThread(SelectPerkPacket::handle)
                .add();

        CHANNEL.messageBuilder(PurchaseItemPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PurchaseItemPacket::encode)
                .decoder(PurchaseItemPacket::decode)
                .consumerMainThread(PurchaseItemPacket::handle)
                .add();

        CHANNEL.messageBuilder(QTEKeyPressPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(QTEKeyPressPacket::encode)
                .decoder(QTEKeyPressPacket::decode)
                .consumerMainThread(QTEKeyPressPacket::handle)
                .add();

        // Пакеты для пресетов
        CHANNEL.messageBuilder(SavePresetPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SavePresetPacket::encode)
                .decoder(SavePresetPacket::decode)
                .consumerMainThread(SavePresetPacket::handle)
                .add();

        CHANNEL.messageBuilder(ApplyPresetPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ApplyPresetPacket::encode)
                .decoder(ApplyPresetPacket::decode)
                .consumerMainThread(ApplyPresetPacket::handle)
                .add();

        CHANNEL.messageBuilder(DeletePresetPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(DeletePresetPacket::encode)
                .decoder(DeletePresetPacket::decode)
                .consumerMainThread(DeletePresetPacket::handle)
                .add();

        CHANNEL.messageBuilder(ToggleCosmeticPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ToggleCosmeticPacket::encode)
                .decoder(ToggleCosmeticPacket::decode)
                .consumerMainThread(ToggleCosmeticPacket::handle)
                .add();

        // Пакет синхронизации маны
        CHANNEL.messageBuilder(SyncManaPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncManaPacket::encode)
                .decoder(SyncManaPacket::decode)
                .consumerMainThread(SyncManaPacket::handle)
                .add();

        CHANNEL.messageBuilder(FleshHeapSyncPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(FleshHeapSyncPacket::decode)
                .encoder(FleshHeapSyncPacket::encode)
                .consumerMainThread(FleshHeapSyncPacket::handle)
                .add();

        // Регистрация пакета для открытия GUI (сервер -> клиент)
        CHANNEL.messageBuilder(OpenResurrectionGuiPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(OpenResurrectionGuiPacket::new)
                .encoder(OpenResurrectionGuiPacket::toBytes)
                .consumerMainThread(OpenResurrectionGuiPacket::handle)
                .add();

        // Регистрация пакета для воскрешения (клиент -> сервер)
        CHANNEL.messageBuilder(ResurrectPlayerPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .decoder(ResurrectPlayerPacket::new)
                .encoder(ResurrectPlayerPacket::toBytes)
                .consumerMainThread(ResurrectPlayerPacket::handle)
                .add();

        // Запрос списка мёртвых игроков (клиент -> сервер)
        CHANNEL.messageBuilder(RequestDeadPlayersPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .decoder(RequestDeadPlayersPacket::decode)
                .encoder(RequestDeadPlayersPacket::encode)
                .consumerMainThread(RequestDeadPlayersPacket::handle)
                .add();

    // Синхронизация списка мёртвых игроков (сервер -> клиент)
        CHANNEL.messageBuilder(SyncDeadPlayersPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(SyncDeadPlayersPacket::decode)
                .encoder(SyncDeadPlayersPacket::encode)
                .consumerMainThread(SyncDeadPlayersPacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenCharacterMenuPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenCharacterMenuPacket::encode)
                .decoder(OpenCharacterMenuPacket::decode)
                .consumerMainThread(OpenCharacterMenuPacket::handle)
                .add();

        // Пакеты для выбора персонажей (Client -> Server)
        CHANNEL.messageBuilder(SelectCharacterPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(SelectCharacterPacket::encode)
                .decoder(SelectCharacterPacket::decode)
                .consumerMainThread(SelectCharacterPacket::handle)
                .add();

        CHANNEL.messageBuilder(ReadyStatusPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ReadyStatusPacket::encode)
                .decoder(ReadyStatusPacket::decode)
                .consumerMainThread(ReadyStatusPacket::handle)
                .add();

        CHANNEL.messageBuilder(StartTrackingPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .decoder(StartTrackingPacket::decode)
                .encoder(StartTrackingPacket::encode)
                .consumerMainThread(StartTrackingPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncTabletCooldownPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(SyncTabletCooldownPacket::decode)
                .encoder(SyncTabletCooldownPacket::encode)
                .consumerMainThread(SyncTabletCooldownPacket::handle)
                .add();

        // Пакеты Агента 47
        CHANNEL.messageBuilder(Agent47RequestDataPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .decoder(Agent47RequestDataPacket::decode)
                .encoder(Agent47RequestDataPacket::encode)
                .consumerMainThread(Agent47RequestDataPacket::handle)
                .add();

        CHANNEL.messageBuilder(Agent47SyncDataPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(Agent47SyncDataPacket::decode)
                .encoder(Agent47SyncDataPacket::encode)
                .consumerMainThread(Agent47SyncDataPacket::handle)
                .add();

        CHANNEL.messageBuilder(Agent47PurchasePacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .decoder(Agent47PurchasePacket::decode)
                .encoder(Agent47PurchasePacket::encode)
                .consumerMainThread(Agent47PurchasePacket::handle)
                .add();

        CHANNEL.messageBuilder(Agent47UpdateMoneyPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(Agent47UpdateMoneyPacket::decode)
                .encoder(Agent47UpdateMoneyPacket::encode)
                .consumerMainThread(Agent47UpdateMoneyPacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenMedicTabletPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(OpenMedicTabletPacket::decode)
                .encoder(OpenMedicTabletPacket::encode)
                .consumerMainThread(OpenMedicTabletPacket::handle)
                .add();

        // Пакеты для голосования за карту
        CHANNEL.messageBuilder(MapVotingPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MapVotingPacket::encode)
                .decoder(MapVotingPacket::new)
                .consumerMainThread(MapVotingPacket::handle)
                .add();

        CHANNEL.messageBuilder(MapVotingResultPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MapVotingResultPacket::encode)
                .decoder(MapVotingResultPacket::new)
                .consumerMainThread(MapVotingResultPacket::handle)
                .add();

        CHANNEL.messageBuilder(PlayerVotePacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PlayerVotePacket::encode)
                .decoder(PlayerVotePacket::new)
                .consumerMainThread(PlayerVotePacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenVotingMenuPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(OpenVotingMenuPacket::encode)
                .decoder(OpenVotingMenuPacket::new)
                .consumerMainThread(OpenVotingMenuPacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenGuidePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(OpenGuidePacket::decode)
                .encoder(OpenGuidePacket::encode)
                .consumerMainThread(OpenGuidePacket::handle)
                .add();

        CHANNEL.messageBuilder(ActivateArmorAbilityPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .decoder(ActivateArmorAbilityPacket::decode)
                .encoder(ActivateArmorAbilityPacket::encode)
                .consumerMainThread(ActivateArmorAbilityPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncAbilityCooldownPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(SyncAbilityCooldownPacket::decode)
                .encoder(SyncAbilityCooldownPacket::encode)
                .consumerMainThread(SyncAbilityCooldownPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncGeneratorPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(SyncGeneratorPacket::new)
                .encoder(SyncGeneratorPacket::encode)
                .consumerMainThread(SyncGeneratorPacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenSettingsMenuPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenSettingsMenuPacket::encode)
                .decoder(OpenSettingsMenuPacket::decode)
                .consumerMainThread(OpenSettingsMenuPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncSettingsPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncSettingsPacket::encode)
                .decoder(SyncSettingsPacket::decode)
                .consumerMainThread(SyncSettingsPacket::handle)
                .add();

        CHANNEL.messageBuilder(UpdateSettingsPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(UpdateSettingsPacket::encode)
                .decoder(UpdateSettingsPacket::decode)
                .consumerMainThread(UpdateSettingsPacket::handle)
                .add();

        CHANNEL.messageBuilder(GiveSettingsToAllPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(GiveSettingsToAllPacket::encode)
                .decoder(GiveSettingsToAllPacket::decode)
                .consumerMainThread(GiveSettingsToAllPacket::handle)
                .add();

        CHANNEL.messageBuilder(DownedHudPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DownedHudPacket::encode)
                .decoder(DownedHudPacket::decode)
                .consumerMainThread(DownedHudPacket::handle)
                .add();

        CHANNEL.messageBuilder(OpenCocoonNeedleMinigamePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OpenCocoonNeedleMinigamePacket::encode)
                .decoder(OpenCocoonNeedleMinigamePacket::decode)
                .consumerMainThread(OpenCocoonNeedleMinigamePacket::handle)
                .add();

        CHANNEL.messageBuilder(CocoonNeedleMinigameResultPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(CocoonNeedleMinigameResultPacket::encode)
                .decoder(CocoonNeedleMinigameResultPacket::decode)
                .consumerMainThread(CocoonNeedleMinigameResultPacket::handle)
                .add();

        CHANNEL.registerMessage(
                     packetId++,
                     SyncPlaguePacket.class,
                     SyncPlaguePacket::encode,
                     SyncPlaguePacket::decode,
                     SyncPlaguePacket::handle
                 );

        CHANNEL.registerMessage(
                packetId++,
                SyncHackDataPacket.class,
                SyncHackDataPacket::encode,
                SyncHackDataPacket::decode,
                SyncHackDataPacket::handle);

        CHANNEL.registerMessage(packetId++, SyncAddictionPacket.class,
                SyncAddictionPacket::encode, SyncAddictionPacket::decode, SyncAddictionPacket::handle);

        CHANNEL.registerMessage(packetId++, SyncAddictionVisibilityPacket.class,
                SyncAddictionVisibilityPacket::encode, SyncAddictionVisibilityPacket::decode, SyncAddictionVisibilityPacket::handle);

        CHANNEL.registerMessage(packetId++, SyncFurySwipesPacket.class,
                SyncFurySwipesPacket::encode, SyncFurySwipesPacket::decode, SyncFurySwipesPacket::handle);
        CHANNEL.registerMessage(packetId++, SyncFurySwipesTargetPacket.class,
                SyncFurySwipesTargetPacket::encode, SyncFurySwipesTargetPacket::decode, SyncFurySwipesTargetPacket::handle);

        CHANNEL.registerMessage(
                packetId++,
                SyncPlayerClassPacket.class,
                SyncPlayerClassPacket::encode,
                SyncPlayerClassPacket::decode,
                SyncPlayerClassPacket::handle
        );

        CHANNEL.registerMessage(packetId++, SyncRemotePlayerClassPacket.class,
                SyncRemotePlayerClassPacket::encode, SyncRemotePlayerClassPacket::decode,
                SyncRemotePlayerClassPacket::handle);

        CHANNEL.registerMessage(packetId++, SyncNightmarePacket.class,
                SyncNightmarePacket::encode, SyncNightmarePacket::decode, SyncNightmarePacket::handle);
        CHANNEL.messageBuilder(NightmareScreamerPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(NightmareScreamerPacket::encode)
                .decoder(NightmareScreamerPacket::decode)
                .consumerMainThread(NightmareScreamerPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncGhostPossessionPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncGhostPossessionPacket::encode)
                .decoder(SyncGhostPossessionPacket::decode)
                .consumerMainThread(SyncGhostPossessionPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncGhostVisibilityPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncGhostVisibilityPacket::encode)
                .decoder(SyncGhostVisibilityPacket::decode)
                .consumerMainThread(SyncGhostVisibilityPacket::handle)
                .add();

        CHANNEL.messageBuilder(SyncJackpotMusicPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncJackpotMusicPacket::encode)
                .decoder(SyncJackpotMusicPacket::decode)
                .consumerMainThread(SyncJackpotMusicPacket::handle)
                .add();

        CHANNEL.messageBuilder(Agent47HeldTabletDataPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .decoder(Agent47HeldTabletDataPacket::decode)
                .encoder(Agent47HeldTabletDataPacket::encode)
                .consumerMainThread(Agent47HeldTabletDataPacket::handle)
                .add();

        CHANNEL.messageBuilder(SelectiveGlowPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SelectiveGlowPacket::encode)
                .decoder(SelectiveGlowPacket::decode)
                .consumerMainThread(SelectiveGlowPacket::handle)
                .add();

        CHANNEL.messageBuilder(ClientParticleEffectPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ClientParticleEffectPacket::encode)
                .decoder(ClientParticleEffectPacket::decode)
                .consumerMainThread(ClientParticleEffectPacket::handle)
                .add();

        CHANNEL.messageBuilder(ScreamPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ScreamPacket::encode)
                .decoder(ScreamPacket::decode)
                .consumerMainThread(ScreamPacket::handle)
                .add();

        CHANNEL.messageBuilder(FlowerTrailPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(FlowerTrailPacket::encode)
                .decoder(FlowerTrailPacket::decode)
                .consumerMainThread(FlowerTrailPacket::handle)
                .add();

        CHANNEL.messageBuilder(BouquetPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BouquetPacket::encode)
                .decoder(BouquetPacket::decode)
                .consumerMainThread(BouquetPacket::handle)
                .add();

        CHANNEL.messageBuilder(BudDispatcherPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BudDispatcherPacket::encode)
                .decoder(BudDispatcherPacket::decode)
                .consumerMainThread(BudDispatcherPacket::handle)
                .add();

        CHANNEL.messageBuilder(PaintPuddlePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PaintPuddlePacket::encode)
                .decoder(PaintPuddlePacket::decode)
                .consumerMainThread(PaintPuddlePacket::handle)
                .add();

        CHANNEL.messageBuilder(PaintQteStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PaintQteStatePacket::encode)
                .decoder(PaintQteStatePacket::decode)
                .consumerMainThread(PaintQteStatePacket::handle)
                .add();

        CHANNEL.messageBuilder(PaintQtePressPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PaintQtePressPacket::encode)
                .decoder(PaintQtePressPacket::decode)
                .consumerMainThread(PaintQtePressPacket::handle)
                .add();

        CHANNEL.messageBuilder(PinkOrchidStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PinkOrchidStatePacket::encode)
                .decoder(PinkOrchidStatePacket::decode)
                .consumerMainThread(PinkOrchidStatePacket::handle)
                .add();

        CHANNEL.messageBuilder(PinkOrchidAppearancePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PinkOrchidAppearancePacket::encode)
                .decoder(PinkOrchidAppearancePacket::decode)
                .consumerMainThread(PinkOrchidAppearancePacket::handle)
                .add();

        CHANNEL.messageBuilder(SberSproutStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SberSproutStatePacket::encode)
                .decoder(SberSproutStatePacket::decode)
                .consumerMainThread(SberSproutStatePacket::handle)
                .add();

        CHANNEL.messageBuilder(ColorRouletteStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ColorRouletteStatePacket::encode)
                .decoder(ColorRouletteStatePacket::decode)
                .consumerMainThread(ColorRouletteStatePacket::handle)
                .add();

        CHANNEL.messageBuilder(ColorRouletteStopPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ColorRouletteStopPacket::encode)
                .decoder(ColorRouletteStopPacket::decode)
                .consumerMainThread(ColorRouletteStopPacket::handle)
                .add();

        CHANNEL.messageBuilder(ColorRouletteComputerMarkersPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ColorRouletteComputerMarkersPacket::encode)
                .decoder(ColorRouletteComputerMarkersPacket::decode)
                .consumerMainThread(ColorRouletteComputerMarkersPacket::handle);

        CHANNEL.messageBuilder(DeathTeleportWarningPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DeathTeleportWarningPacket::encode)
                .decoder(DeathTeleportWarningPacket::decode)
                .consumerMainThread(DeathTeleportWarningPacket::handle)
                .add();

        CHANNEL.messageBuilder(PreGameReadyStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PreGameReadyStatePacket::encode)
                .decoder(PreGameReadyStatePacket::decode)
                .consumerMainThread(PreGameReadyStatePacket::handle)
                .add();

        CHANNEL.messageBuilder(WardenFormPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenFormPacket::encode)
                .decoder(WardenFormPacket::decode)
                .consumerMainThread(WardenFormPacket::handle)
                .add();

        CHANNEL.messageBuilder(WardenNoisePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenNoisePacket::encode)
                .decoder(WardenNoisePacket::decode)
                .consumerMainThread(WardenNoisePacket::handle)
                .add();

        CHANNEL.messageBuilder(WardenShriekerEchoPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenShriekerEchoPacket::encode).decoder(WardenShriekerEchoPacket::decode)
                .consumerMainThread(WardenShriekerEchoPacket::handle).add();
        CHANNEL.messageBuilder(WardenShriekSoundPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenShriekSoundPacket::encode).decoder(WardenShriekSoundPacket::decode)
                .consumerMainThread(WardenShriekSoundPacket::handle).add();

        CHANNEL.messageBuilder(WardenSniffPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(WardenSniffPacket::encode).decoder(WardenSniffPacket::decode)
                .consumerMainThread(WardenSniffPacket::handle).add();
        CHANNEL.messageBuilder(WardenScentPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenScentPacket::encode).decoder(WardenScentPacket::decode)
                .consumerMainThread(WardenScentPacket::handle).add();

        CHANNEL.messageBuilder(WardenCombatInputPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(WardenCombatInputPacket::encode).decoder(WardenCombatInputPacket::decode)
                .consumerMainThread(WardenCombatInputPacket::handle).add();
        CHANNEL.messageBuilder(WardenCombatStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenCombatStatePacket::encode).decoder(WardenCombatStatePacket::decode)
                .consumerMainThread(WardenCombatStatePacket::handle).add();
        CHANNEL.messageBuilder(WardenWavePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenWavePacket::encode).decoder(WardenWavePacket::decode)
                .consumerMainThread(WardenWavePacket::handle).add();

        CHANNEL.messageBuilder(WardenMeleeFeedbackPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenMeleeFeedbackPacket::encode).decoder(WardenMeleeFeedbackPacket::decode)
                .consumerMainThread(WardenMeleeFeedbackPacket::handle).add();

        CHANNEL.messageBuilder(WardenAnimationPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenAnimationPacket::encode).decoder(WardenAnimationPacket::decode)
                .consumerMainThread(WardenAnimationPacket::handle).add();

        CHANNEL.messageBuilder(Scp173HoldPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Scp173HoldPacket::encode).decoder(Scp173HoldPacket::decode)
                .consumerMainThread(Scp173HoldPacket::handle).add();

        CHANNEL.messageBuilder(Scp173FormPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Scp173FormPacket::encode).decoder(Scp173FormPacket::decode)
                .consumerMainThread(Scp173FormPacket::handle).add();

        CHANNEL.messageBuilder(Scp173InputPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(Scp173InputPacket::encode).decoder(Scp173InputPacket::decode)
                .consumerMainThread(Scp173InputPacket::handle).add();
        CHANNEL.messageBuilder(Scp173StatusPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Scp173StatusPacket::encode).decoder(Scp173StatusPacket::decode)
                .consumerMainThread(Scp173StatusPacket::handle).add();

        CHANNEL.messageBuilder(WardenStaminaPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WardenStaminaPacket::encode).decoder(WardenStaminaPacket::decode)
                .consumerMainThread(WardenStaminaPacket::handle).add();

        // Preserve the retired message's ID; no effect or sender remains.
        CHANNEL.messageBuilder(org.example.maniacrevolution.atmosphere.ChaseStatePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(org.example.maniacrevolution.atmosphere.ChaseStatePacket::encode)
                .decoder(org.example.maniacrevolution.atmosphere.ChaseStatePacket::decode)
                .consumerMainThread(org.example.maniacrevolution.atmosphere.ChaseStatePacket::handle).add();

        CHANNEL.messageBuilder(KeeperVisionPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(KeeperVisionPacket::encode).decoder(KeeperVisionPacket::decode)
                .consumerMainThread(KeeperVisionPacket::handle).add();

        CHANNEL.messageBuilder(StaminaSyncPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StaminaSyncPacket::encode).decoder(StaminaSyncPacket::decode)
                .consumerMainThread(StaminaSyncPacket::handle).add();
        CHANNEL.messageBuilder(DashStartedPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DashStartedPacket::encode).decoder(DashStartedPacket::decode)
                .consumerMainThread(DashStartedPacket::handle).add();
        CHANNEL.messageBuilder(DownedPosePacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DownedPosePacket::encode).decoder(DownedPosePacket::decode)
                .consumerMainThread(DownedPosePacket::handle).add();
        CHANNEL.messageBuilder(MimicFormPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MimicFormPacket::encode).decoder(MimicFormPacket::decode)
                .consumerMainThread(MimicFormPacket::handle).add();

        Maniacrev.LOGGER.info("Network packets registered: {} packets", packetId);
    }

    // Утилитные методы для отправки пакетов

    /**
     * Отправляет пакет конкретному игроку (Server -> Client)
     */
    public static <MSG> void send(MSG message, ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    /**
     * Отправляет пакет конкретному игроку
     */
    public static <MSG> void sendToPlayer(MSG message, ServerPlayer player) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    public static <MSG> void sendToTrackingPlayer(MSG message, ServerPlayer player) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player), message);
    }

    /**
     * Отправляет пакет всем игрокам на сервере
     */
    public static <MSG> void sendToAllPlayers(MSG message) {
        CHANNEL.send(PacketDistributor.ALL.noArg(), message);
    }

    /**
     * Отправляет пакет на сервер (используется на клиенте)
     */
    public static <MSG> void sendToServer(MSG message) {
        CHANNEL.sendToServer(message);
    }

    /**
     * Отправляет пакет всем игрокам рядом с точкой
     */
    public static <MSG> void sendToNearby(MSG message, ServerPlayer player, double radius) {
        CHANNEL.send(
                PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                        player.getX(),
                        player.getY(),
                        player.getZ(),
                        radius,
                        player.level().dimension()
                )),
                message
        );
    }
}
