package gtnhexport;

import java.util.Arrays;
import java.util.List;

import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;

/** {@code /gtnhexport start [probe] | status | abbrechen | speichermarke}, nur Konsole oder OP. */
public final class BefehlExport extends CommandBase {

    @Override
    public String getCommandName() {
        return "gtnhexport";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/gtnhexport start [probe] | status | abbrechen | speichermarke";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 4;
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        String was = args.length == 0 ? "status" : args[0];
        switch (was) {
            case "start": {
                boolean probe = args.length > 1 && "probe".equals(args[1]);
                try {
                    Exporter.Lauf l = Exporter.starten(probe, null);
                    melde(sender, "Export gestartet (" + (probe ? "Probe" : "voll") + "): " + l.schreiber.ziel());
                } catch (Exception e) {
                    melde(sender, "Nicht gestartet: " + e.getMessage());
                    GtnhExport.LOG.warn("Export nicht gestartet", e);
                }
                break;
            }
            case "speichermarke": {
                try {
                    melde(sender, "Speichermarke: " + Speichermarke.setzen());
                } catch (Exception e) {
                    melde(sender, "Speichermarke fehlgeschlagen: " + e.getMessage());
                    GtnhExport.LOG.warn("Speichermarke fehlgeschlagen", e);
                }
                break;
            }
            case "abbrechen": {
                Exporter.Lauf l = Exporter.aktiv();
                if (l == null) melde(sender, "Es läuft kein Export.");
                else if (l.job.abbrechen("abgebrochen per Befehl")) melde(sender, "Export abgebrochen.");
                else melde(sender, "Der Abschluss läuft schon, nicht mehr abbrechbar.");
                break;
            }
            default: {
                Exporter.Lauf l = Exporter.aktiv();
                if (l != null) melde(sender, "Läuft: " + l.job.status());
                else if (Exporter.letzter() != null)
                    melde(sender, "Kein Export aktiv. Letzter: " + Exporter.letzter().job.status());
                else melde(sender, "Kein Export aktiv.");
            }
        }
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        if (args.length == 1)
            return getListOfStringsMatchingLastWord(args, "start", "status", "abbrechen", "speichermarke");
        if (args.length == 2 && "start".equals(args[0])) return Arrays.asList("probe");
        return null;
    }

    private static void melde(ICommandSender sender, String text) {
        sender.addChatMessage(new ChatComponentText("[gtnhexport] " + text));
    }
}
