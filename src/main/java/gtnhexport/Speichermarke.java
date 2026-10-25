package gtnhexport;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.World;

import gtnhexport.job.Json;

/**
 * Für die Momentaufnahme des MCP (bestand/basis): führt {@code save-all flush} auf dem Server-Thread aus und schreibt
 * direkt danach, ohne Spiel-Tick dazwischen, die Uhrzeit nach {@code gtnhexport/speichermarke.json}. Jede Weltdatei,
 * die danach geändert wurde, hat eine spätere Änderungszeit; das Skript im Container verwirft dann die Kopie. Nach der
 * Marke wartet der Server-Thread 25 ms, damit die grobe Zeitstempel-Uhr des Dateisystems nicht stört. {@code flushMs}
 * misst,
 * wie lange {@code save-all flush} den Server-Thread angehalten hat (Kosten der Momentaufnahme).
 */
public final class Speichermarke {

    private Speichermarke() {}

    /** Absender, der die Antworten von save-all mitschreibt (um „commands.save.failed“ zu erkennen). */
    private static final class Mitschrift implements ICommandSender {

        final List<IChatComponent> meldungen = new ArrayList<>();
        final MinecraftServer server;

        Mitschrift(MinecraftServer server) {
            this.server = server;
        }

        @Override
        public String getCommandSenderName() {
            return "gtnhexport";
        }

        @Override
        public IChatComponent func_145748_c_() {
            return new net.minecraft.util.ChatComponentText(getCommandSenderName());
        }

        @Override
        public void addChatMessage(IChatComponent c) {
            meldungen.add(c);
        }

        @Override
        public boolean canCommandSenderUseCommand(int level, String befehl) {
            return true;
        }

        @Override
        public ChunkCoordinates getPlayerCoordinates() {
            return new ChunkCoordinates(0, 0, 0);
        }

        @Override
        public World getEntityWorld() {
            return server.worldServers[0];
        }
    }

    /** Speichert, schreibt die Marke und gibt sie als Text zurück. Wirft, wenn das Speichern fehlschlägt. */
    public static String setzen() throws IOException {
        MinecraftServer server = MinecraftServer.getServer();
        Mitschrift m = new Mitschrift(server);
        long start = System.nanoTime();
        server.getCommandManager()
            .executeCommand(m, "save-all flush");
        long flushMs = (System.nanoTime() - start) / 1_000_000;
        for (IChatComponent c : m.meldungen) {
            if (c instanceof ChatComponentTranslation
                && "commands.save.failed".equals(((ChatComponentTranslation) c).getKey()))
                throw new IOException("save-all meldet Fehler: " + c.getUnformattedText());
        }
        long millis = System.currentTimeMillis();
        // Linux setzt Datei-Zeitstempel mit grober Uhr (einige ms). Der Server-Thread wartet deshalb einmal kurz:
        // Jeder spätere Schreibvorgang (Autosave, Logout) bekommt so sicher eine Änderungszeit nach der Marke.
        try {
            Thread.sleep(25);
        } catch (InterruptedException e) {
            Thread.currentThread()
                .interrupt();
        }
        String json = Json.objekt()
            .feld("millis", millis)
            .feld("meldungen", m.meldungen.size())
            .feld("flushMs", flushMs)
            .fertig();
        File ordner = Exporter.ordner();
        Files.createDirectories(ordner.toPath());
        File tmp = new File(ordner, ".speichermarke.tmp");
        Files.write(tmp.toPath(), json.getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(), new File(ordner, "speichermarke.json").toPath(), StandardCopyOption.ATOMIC_MOVE);
        return json;
    }
}
