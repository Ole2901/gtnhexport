package gtnhexport;

import java.io.File;

import net.minecraft.launchwrapper.Launch;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.event.FMLServerStartedEvent;
import cpw.mods.fml.common.event.FMLServerStartingEvent;
import cpw.mods.fml.common.event.FMLServerStoppingEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/**
 * Exportiert Rezepte, GT-Maschinen, Materialien und das Ore Dictionary des Servers als Dateien für den GTNH-MCP
 * (Model Context Protocol). Reine Server-Mod: {@code acceptableRemoteVersions = "*"}, keine Blöcke, Items,
 * Pakete oder Mixins.
 */
@Mod(
    modid = GtnhExport.MODID,
    name = "GTNH-Export",
    version = Tags.VERSION,
    acceptedMinecraftVersions = "[1.7.10]",
    acceptableRemoteVersions = "*")
public class GtnhExport {

    public static final String MODID = "gtnhexport";
    public static final Logger LOG = LogManager.getLogger(MODID);

    public static Konfig konfig;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        konfig = Konfig.lade(event.getSuggestedConfigurationFile());
        FMLCommonHandler.instance()
            .bus()
            .register(this);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        Exporter.altlastenLoeschen();
        event.registerServerCommand(new BefehlExport());
    }

    /**
     * Selbsttest nur im Dev-Server mit Markerdatei {@code gtnhexport-selbsttest}; die Klasse fehlt in der Release-Jar.
     */
    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent event) {
        if (!new File("gtnhexport-selbsttest").exists()) return;
        if (!Boolean.TRUE.equals(Launch.blackboard.get("fml.deobfuscatedEnvironment"))) {
            LOG.warn("Markerdatei gtnhexport-selbsttest gefunden, aber keine Entwicklungsumgebung: ignoriert");
            return;
        }
        try {
            Class.forName("gtnhexport.dev.Selbsttest")
                .getMethod("starten")
                .invoke(null);
        } catch (ReflectiveOperationException e) {
            LOG.error("Selbsttest nicht verfügbar", e);
        }
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        Exporter.herunterfahren();
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Exporter.tick();
        if (selbsttestTick != null) selbsttestTick.run();
    }

    /** Vom Selbsttest gesetzt, läuft nach jedem Export-Tick. */
    public static Runnable selbsttestTick;
}
