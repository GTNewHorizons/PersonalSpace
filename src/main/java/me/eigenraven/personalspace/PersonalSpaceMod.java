package me.eigenraven.personalspace;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.play.server.S2BPacketChangeGameState;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.WorldEvent;

import org.apache.commons.lang3.tuple.MutablePair;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.common.collect.Lists;

import appeng.api.AEApi;
import appeng.api.IAppEngApi;
import appeng.api.features.IWorldGen;
import codechicken.lib.packet.PacketCustom;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.Optional;
import cpw.mods.fml.common.SidedProxy;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLInterModComms;
import cpw.mods.fml.common.event.FMLLoadCompleteEvent;
import cpw.mods.fml.common.event.FMLMissingMappingsEvent;
import cpw.mods.fml.common.event.FMLPostInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerAboutToStartEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppedEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import cpw.mods.fml.common.eventhandler.Event.Result;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.NetworkHandshakeEstablished;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.registry.EntityRegistry;
import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.ReflectionHelper;
import cpw.mods.fml.relauncher.Side;
import gnu.trove.list.array.TIntArrayList;
import gnu.trove.map.hash.TIntObjectHashMap;
import me.eigenraven.personalspace.block.PortalBlock;
import me.eigenraven.personalspace.block.PortalEntityItem;
import me.eigenraven.personalspace.block.PortalItem;
import me.eigenraven.personalspace.block.PortalTileEntity;
import me.eigenraven.personalspace.config.Config;
import me.eigenraven.personalspace.net.Packets;
import me.eigenraven.personalspace.world.DimensionConfig;
import me.eigenraven.personalspace.world.PersonalWorldProvider;

@Mod(
        modid = "personalspace",
        version = Tags.VERSION,
        name = PersonalSpaceMod.MODNAME,
        acceptedMinecraftVersions = "[1.7.10]",
        dependencies = "after:utilityworlds;after:appliedenergistics2-core;after:GalaxySpace;after:Thaumcraft")
public class PersonalSpaceMod {

    public static final String MODID = "personalspace";
    public static final String MODNAME = "PersonalSpace";

    public static final String DIM_METADATA_FILE = "personalspace_metadata.cfg";

    @Mod.Instance
    public static PersonalSpaceMod INSTANCE;

    public static Logger LOG = LogManager.getLogger(MODID);

    @SidedProxy(
            clientSide = "me.eigenraven.personalspace.ClientProxy",
            serverSide = "me.eigenraven.personalspace.CommonProxy")
    public static CommonProxy proxy;

    public static PortalBlock BLOCK_PORTAL, BP_MIGRATION_2, BP_MIGRATION_3, BP_MIGRATION_4;

    public static final String CHANNEL = MODID;

    public static List<String> clientAllowedBlocks = Lists.newArrayList();
    public static List<String> clientAllowedBiomes = Lists.newArrayList();
    public static List<String> clientAllowedBoundaryBlocks = Lists.newArrayList();
    public static List<String> clientAllowedGapBlocks = Lists.newArrayList();
    public static List<String> clientAllowedCenterBlocks = Lists.newArrayList();

    private boolean stopping = false;
    private static Field worldInfoField = null;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        if (Loader.isModLoaded("utilityworlds")) {
            throw new RuntimeException(
                    "Personal space mod cannot be loaded in the same instance with utilityworlds mod, because it replaces its functionality");
        }
        if (event.getSide().isClient()) {
            PacketCustom
                    .assignHandler(CHANNEL, (PacketCustom.IClientPacketHandler) Packets.INSTANCE::handleClientPacket);
        }
        PacketCustom.assignHandler(CHANNEL, (PacketCustom.IServerPacketHandler) Packets.INSTANCE::handleServerPacket);
        NetworkRegistry.INSTANCE.newEventDrivenChannel(CHANNEL + "_event").register(this);
        proxy.preInit(event);
        BLOCK_PORTAL = new PortalBlock(false);
        BP_MIGRATION_2 = new PortalBlock(true);
        BP_MIGRATION_3 = new PortalBlock(true);
        BP_MIGRATION_4 = new PortalBlock(true);
        GameRegistry.registerBlock(BLOCK_PORTAL, PortalItem.class, "personalPortal");
        GameRegistry.registerBlock(BP_MIGRATION_2, PortalItem.class, "personalPortal_migration2");
        GameRegistry.registerBlock(BP_MIGRATION_3, PortalItem.class, "personalPortal_migration3");
        GameRegistry.registerBlock(BP_MIGRATION_4, PortalItem.class, "personalPortal_migration4");
        GameRegistry.registerTileEntityWithAlternatives(
                PortalTileEntity.class,
                "personalspace:personalPortal",
                "uw_portal_te");
        EntityRegistry.registerModEntity(PortalEntityItem.class, "PortalItem", 1, this, 64, 20, true);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init(event);
        if (Loader.isModLoaded("appliedenergistics2-core")) {
            removeAe2Meteors();
        }

        MinecraftForge.EVENT_BUS.register(this);
        FMLCommonHandler.instance().bus().register(this);
    }

    @Optional.Method(modid = "appliedenergistics2-core")
    private void removeAe2Meteors() {
        IAppEngApi aeApi = AEApi.instance();
        if (aeApi == null) {
            return;
        }
        aeApi.registries().worldgen()
                .disableWorldGenForProviderID(IWorldGen.WorldGenType.Meteorites, PersonalWorldProvider.class);
    }

    @Mod.EventHandler
    // postInit "Handle interaction with other mods, complete your setup based on this."
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit(event);
    }

    @Mod.EventHandler
    public void completeInit(FMLLoadCompleteEvent event) {
        proxy.completeInit(event);
        Config.validateBlocks();
    }

    @Mod.EventHandler
    public void serverAboutToStart(FMLServerAboutToStartEvent event) {
        stopping = false;
        proxy.serverAboutToStart(event);
        loadDimensionConfigs();
    }

    @Mod.EventHandler
    // register server commands in this event handler
    public void serverStarting(FMLServerStartingEvent event) {
        proxy.serverStarting(event);
        event.registerServerCommand(new PersonalSpaceCommand());
    }

    void loadDimensionConfigs() {
        try {
            deregisterDimensions(false);
            File saveDir = DimensionManager.getCurrentSaveRootDirectory();
            if (saveDir == null || !saveDir.isDirectory()) {
                return;
            }
            LOG.info("Searching for PS worlds at {}", saveDir.getPath());
            for (File dir : Objects.requireNonNull(saveDir.listFiles())) {
                if (!dir.isDirectory()) {
                    continue;
                }
                File dimConfig = new File(dir, DIM_METADATA_FILE);
                if (dimConfig.exists() && dimConfig.isFile()) {
                    try {
                        DimensionConfig dimCfg = new DimensionConfig();
                        int dimId = dimCfg.syncWithFile(dimConfig, false, 0);
                        dimCfg.setSaveDirOverride(dir.getName());
                        dimCfg.registerWithDimensionManager(dimId, false);
                        LOG.info("Loaded PersonalSpace world {} (at {})", dimId, dir.getName());
                    } catch (Exception e) {
                        LOG.error("Couldn't load personal dimension data from " + dimConfig.getPath(), e);
                    }
                    continue;
                }
                // Metadata not found, test for UW worlds.
                MutablePair<DimensionConfig, Integer> dc = DimensionConfig.fromUtilityWorldsWorld(dir.getName());
                if (dc != null) {
                    dc.getLeft().registerWithDimensionManager(dc.getRight(), false);
                    saveConfig(dc.getRight(), dc.getLeft());
                    LOG.info("Migrated world {} (at {}) from utilityworlds", dc.getRight(), dir.getName());
                }
            }
            bulkDimSettingsUpdate();
        } catch (Exception e) {
            LOG.error("Caught error while loading and registering personal space dimensions", e);
        }
    }

    private void saveConfig(int dimId, DimensionConfig config) throws IOException {
        File saveDir = DimensionManager.getCurrentSaveRootDirectory();
        if (saveDir == null || !saveDir.isDirectory()) {
            return;
        }
        saveDir = new File(saveDir, config.getSaveDir(dimId));
        if (!(saveDir.exists() && saveDir.isDirectory())) {
            if (!saveDir.mkdirs()) {
                throw new IOException(
                        "Couldn't create save directory for personal dimension " + config.getSaveDir(dimId));
            }
        }
        File dataFile = new File(saveDir, DIM_METADATA_FILE);
        config.syncWithFile(dataFile, true, dimId);
    }

    @SubscribeEvent
    public void onBedInteraction(PlayerInteractEvent event) {
        if (event.action == PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK
                && event.world.provider instanceof PersonalWorldProvider
                && event.world.getBlock(event.x, event.y, event.z) == Blocks.bed) {
            event.useBlock = Result.DENY;
        }
    }

    @SubscribeEvent
    public void worldLoad(WorldEvent.Load event) {
        if (event.world.isRemote) return;
        if (!(event.world.provider instanceof PersonalWorldProvider provider)) return;
        DimensionConfig config = provider.getConfig();
        if (config == null) return;
        try {
            WorldInfo derivedInfo = event.world.getWorldInfo();
            WorldInfo standaloneInfo = new WorldInfo(derivedInfo.cloneNBTCompound(null));
            // DerivedWorldInfo.cloneNBTCompound writes its own default fields, not the
            // delegate's values. Copy time/weather from the live getters which delegate correctly.
            standaloneInfo.setWorldTime(derivedInfo.getWorldTime());
            standaloneInfo.setRaining(derivedInfo.isRaining());
            standaloneInfo.setRainTime(derivedInfo.getRainTime());
            standaloneInfo.setThundering(derivedInfo.isThundering());
            standaloneInfo.setThunderTime(derivedInfo.getThunderTime());

            if (config.isTimeDataPersisted()) {
                config.applyTimeTo(standaloneInfo);
                LOG.info("Restored persisted time/weather for personal dimension {}", provider.dimensionId);
            } else {
                config.captureTimeFrom(standaloneInfo);
                LOG.info(
                        "Initialized time/weather from overworld for personal dimension {} (first load)",
                        provider.dimensionId);
            }

            if (!config.isWeatherEnabled()) {
                standaloneInfo.setRaining(false);
                standaloneInfo.setThundering(false);
            }

            if (worldInfoField == null) {
                worldInfoField = ReflectionHelper.findField(World.class, "worldInfo", "field_72986_A");
            }
            worldInfoField.set(event.world, standaloneInfo);
        } catch (Exception e) {
            LOG.error("Failed to decouple WorldInfo for dimension " + provider.dimensionId, e);
        }
    }

    @SubscribeEvent
    public void worldSave(WorldEvent.Save event) {
        if (event.world.isRemote) return;
        if (!(event.world.provider instanceof PersonalWorldProvider provider)) return;
        DimensionConfig config = provider.getConfig();
        if (config == null) return;
        try {
            config.captureTimeFrom(event.world.getWorldInfo());
            if (!config.needsSaving()) return;
            saveConfig(provider.dimensionId, config);
        } catch (Exception e) {
            LOG.fatal("Couldn't save personal dimension data for " + event.world.provider.getDimensionName(), e);
        }
    }

    @SubscribeEvent
    public void playerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.player instanceof EntityPlayerMP player)) return;
        WorldServer world = player.mcServer.worldServerForDimension(event.toDim);
        if (world == null || !(world.provider instanceof PersonalWorldProvider)) return;
        DimensionConfig config = ((PersonalWorldProvider) world.provider).getConfig();
        if (config == null || !config.isWeatherEnabled()) return;
        // Vanilla S2B(1) "begin rain" resets client rainingStrength to 0, and
        // WorldClient.updateWeatherBody is a no-op so it never recovers.
        // S2B(7) sets rainingStrength without the reset.
        float rain = world.getRainStrength(1.0F);
        float thunder = world.getWeightedThunderStrength(1.0F);
        if (rain > 0.0F) {
            player.playerNetServerHandler.sendPacket(new S2BPacketChangeGameState(7, rain));
        }
        if (thunder > 0.0F) {
            player.playerNetServerHandler.sendPacket(new S2BPacketChangeGameState(8, thunder));
        }
    }

    @SubscribeEvent
    public void worldUnload(WorldEvent.Unload event) {
        if (stopping) return;
        if (event.world.isRemote) return;
        if (!(event.world.provider instanceof PersonalWorldProvider provider)) return;
        DimensionConfig config = provider.getConfig();
        if (config == null) return;
        config.captureTimeFrom(event.world.getWorldInfo());
        config.markDirty();
        try {
            saveConfig(provider.dimensionId, config);
        } catch (IOException e) {
            LOG.error("Couldn't save dimension " + provider.dimensionId + " on unload", e);
        }
    }

    private static final String NATURA_MODID = "Natura";
    private static final String NATURA_IMC = "set-worldgen-overrides";
    private static final String NATURA_IMC_DIMS = "dimensions";
    private static final String NATURA_IMC_SETS = "settings";
    private static final int NATURA_DIM_WORLDGEN_CROP_BIT = 1;
    private static final int NATURA_DIM_WORLDGEN_CLOUD_BIT = 2;
    private static final int NATURA_DIM_WORLDGEN_TREE_BIT = 4;

    private static final String THAUMCRAFT_MODID = "Thaumcraft";
    private static Field thaumcraftDimensionBlacklist = null;

    private static int naturaConfigForDim(DimensionConfig config) {
        int gen = 0;
        if (config.isGeneratingVegetation()) {
            gen |= NATURA_DIM_WORLDGEN_CROP_BIT;
            gen |= NATURA_DIM_WORLDGEN_CLOUD_BIT;
        }
        if (config.isGeneratingTrees()) {
            gen |= NATURA_DIM_WORLDGEN_TREE_BIT;
        }
        return gen;
    }

    @SuppressWarnings("unchecked")
    private static HashMap<Integer, Integer> getThaumcraftDimensionBlacklist() {
        if (Loader.isModLoaded(THAUMCRAFT_MODID)) {
            try {
                if (thaumcraftDimensionBlacklist == null) {
                    Class<?> klass = Class.forName("thaumcraft.common.lib.world.ThaumcraftWorldGenerator");
                    thaumcraftDimensionBlacklist = klass.getField("dimensionBlacklist");
                }
                return (HashMap<Integer, Integer>) thaumcraftDimensionBlacklist.get(null);
            } catch (ClassNotFoundException | NoSuchFieldException | IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }
        return null;
    }

    private void bulkDimSettingsUpdate() {
        TIntArrayList dimIds = new TIntArrayList();
        TIntArrayList dimNaturaGens = new TIntArrayList();
        HashMap<Integer, Integer> tcBlacklist = getThaumcraftDimensionBlacklist();
        CommonProxy.getDimensionConfigObjects(false).forEachEntry((dimId, config) -> {
            if (config == null) {
                return true;
            }
            dimIds.add(dimId);
            dimNaturaGens.add(naturaConfigForDim(config));
            if (tcBlacklist != null) {
                if (config.isGeneratingTrees()) {
                    tcBlacklist.remove(dimId);
                } else {
                    tcBlacklist.put(dimId, 1); // disable vegetation but not aura node functionality
                }
            }
            return true;
        });
        if (Loader.isModLoaded(NATURA_MODID) && !dimIds.isEmpty()) {
            NBTTagCompound naturaImc = new NBTTagCompound();
            naturaImc.setIntArray(NATURA_IMC_DIMS, dimIds.toArray());
            naturaImc.setIntArray(NATURA_IMC_SETS, dimNaturaGens.toArray());
            FMLInterModComms.sendRuntimeMessage(this, NATURA_MODID, NATURA_IMC, naturaImc);
        }
    }

    public void onDimSettingsChangeServer(int dimId) {
        DimensionConfig config = DimensionConfig.getForDimension(dimId, false);
        if (config == null) {
            return;
        }
        HashMap<Integer, Integer> tcBlacklist = getThaumcraftDimensionBlacklist();
        if (tcBlacklist != null) {
            if (config.isGeneratingTrees()) {
                tcBlacklist.remove(dimId);
            } else {
                tcBlacklist.put(dimId, 0);
            }
        }
        if (Loader.isModLoaded(NATURA_MODID)) {
            NBTTagCompound naturaImc = new NBTTagCompound();
            naturaImc.setIntArray(NATURA_IMC_DIMS, new int[] { dimId });
            naturaImc.setIntArray(NATURA_IMC_SETS, new int[] { naturaConfigForDim(config) });
            FMLInterModComms.sendRuntimeMessage(this, NATURA_MODID, NATURA_IMC, naturaImc);
        }
    }

    private static boolean thermosLogged = false;

    public static boolean isInThermos() {
        try {
            Class.forName("thermos.ThermosRemapper");
            if (!thermosLogged) {
                thermosLogged = true;
                LOG.warn("Thermos detected, applying workarounds");
            }
            return true;
        } catch (ClassNotFoundException e) {
            if (!thermosLogged) {
                thermosLogged = true;
                LOG.info("Thermos not detected");
            }
            return false;
        }
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent event) {
        proxy.serverStarted(event);
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        stopping = true;
        proxy.serverStopping(event);
        TIntObjectHashMap<DimensionConfig> configs = CommonProxy.getDimensionConfigObjects(false);
        configs.forEachEntry((dimId, dimCfg) -> {
            if (dimCfg == null) return true;
            WorldServer world = DimensionManager.getWorld(dimId);
            if (world != null && !world.isRemote) {
                dimCfg.captureTimeFrom(world.getWorldInfo());
                dimCfg.markDirty();
            }
            return true;
        });
        // Save all dirty configs
        configs.forEachEntry((dimId, dimCfg) -> {
            if (dimCfg == null || !dimCfg.needsSaving()) return true;
            try {
                saveConfig(dimId, dimCfg);
            } catch (IOException e) {
                LOG.error("Couldn't save dimension " + dimId, e);
            }
            return true;
        });
    }

    private void deregisterDimensions(boolean isClient) {
        synchronized (CommonProxy.getDimensionConfigObjects(isClient)) {
            CommonProxy.getDimensionConfigObjects(isClient).forEachEntry((dimId, dimCfg) -> {
                if (DimensionManager.isDimensionRegistered(dimId)) {
                    FMLLog.info("Deregistering PersonalSpace dimension %d", dimId);
                    DimensionManager.unregisterDimension(dimId);
                    if (DimensionManager.unregisterProviderType(dimId).length > 0) {
                        FMLLog.severe(
                                "PersonalSpace dimension id %d has other dimension ids registered for the same provider",
                                dimId);
                    }
                }
                return true;
            });
            CommonProxy.getDimensionConfigObjects(isClient).clear();
        }
    }

    @Mod.EventHandler
    public void serverStopped(FMLServerStoppedEvent event) {
        stopping = false;
        proxy.serverStopped(event);
        deregisterDimensions(false);
        if (FMLCommonHandler.instance().getSide() == Side.CLIENT) {
            deregisterDimensions(true);
            synchronized (CommonProxy.getDimensionConfigObjects(true)) {
                CommonProxy.getDimensionConfigObjects(true).clear();
            }
        }
    }

    @SubscribeEvent
    public void netEventHandler(FMLNetworkEvent.CustomNetworkEvent event) {
        if (event.wrappedEvent instanceof NetworkHandshakeEstablished hs) {
            if (hs.netHandler instanceof NetHandlerPlayServer netHandler) {
                PacketCustom pkt = Packets.INSTANCE.sendWorldList();
                netHandler.sendPacket(pkt.toPacket());
            }
        }
    }

    @SubscribeEvent
    public void clientDisconnectionHandler(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        // clear all dynamic dimensions on disconnection
        deregisterDimensions(true);
        deregisterDimensions(false);
    }

    @Mod.EventHandler
    public void missingMapping(FMLMissingMappingsEvent event) {
        for (FMLMissingMappingsEvent.MissingMapping mapping : event.getAll()) {
            if (mapping.type == GameRegistry.Type.BLOCK) {
                switch (mapping.name) {
                    case "utilityworlds:uw_portal_mining" -> mapping
                            .remap(GameRegistry.findBlock(MODID, "personalPortal"));
                    case "utilityworlds:uw_portal_void" -> mapping
                            .remap(GameRegistry.findBlock(MODID, "personalPortal_migration2"));
                    case "utilityworlds:uw_portal_garden" -> mapping
                            .remap(GameRegistry.findBlock(MODID, "personalPortal_migration3"));
                    case "utilityworlds:uw_portal_return" -> mapping
                            .remap(GameRegistry.findBlock(MODID, "personalPortal_migration4"));
                    default -> {}
                }
            } else if (mapping.type == GameRegistry.Type.ITEM) {
                switch (mapping.name) {
                    case "utilityworlds:uw_portal_mining" -> mapping
                            .remap(GameRegistry.findItem(MODID, "personalPortal"));
                    case "utilityworlds:uw_portal_void" -> mapping
                            .remap(GameRegistry.findItem(MODID, "personalPortal_migration2"));
                    case "utilityworlds:uw_portal_garden" -> mapping
                            .remap(GameRegistry.findItem(MODID, "personalPortal_migration3"));
                    case "utilityworlds:uw_portal_return" -> mapping
                            .remap(GameRegistry.findItem(MODID, "personalPortal_migration4"));
                    default -> {}
                }
            }
        }
    }

    public static void debug(String message) {
        LOG.debug(message);
    }

    public static void info(String message) {
        LOG.info(message);
    }

    public static void warn(String message) {
        LOG.warn(message);
    }

    public static void error(String message) {
        LOG.error(message);
    }
}
