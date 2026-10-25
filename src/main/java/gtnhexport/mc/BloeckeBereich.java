package gtnhexport.mc;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChunkCoordinates;
import net.minecraft.world.World;

import gtnhexport.job.Ausgabe;
import gtnhexport.job.Bereich;
import gtnhexport.job.Json;

/**
 * Alle registrierten Blöcke mit den Eigenschaften, die der Planungsbegleiter für Regen, Platz und Wege braucht. Das
 * Material gilt in 1.7.10 je Block, nicht je Meta. Regen hält ein Block auf, wenn sein Material
 * {@code blocksMovement()} oder {@code isLiquid()} ist ({@code Chunk.getPrecipitationHeight}).
 * <p>
 * {@code kollision} ist eine Probe: {@code getCollisionBoundingBoxFromPool} an einem Luftfeld über dem Spawn (dort
 * sind die Chunks immer geladen, es wird nichts erzeugt). Blöcke, deren Kollision vom Zustand abhängt (Türen, Zäune,
 * Maschinen), liefern hier nur einen Anhaltspunkt; wirft die Probe, fehlt das Feld.
 */
public final class BloeckeBereich implements Bereich {

    private List<Block> bloecke;
    private int i;

    @Override
    public String datei() {
        return "blocks";
    }

    @Override
    public String name() {
        return "bloecke";
    }

    @Override
    public boolean schritt(Ausgabe aus) {
        if (bloecke == null) {
            bloecke = new ArrayList<>();
            for (Object o : Block.blockRegistry) bloecke.add((Block) o);
        }
        if (i >= bloecke.size()) return false;
        Block b = bloecke.get(i++);
        Material m = b.getMaterial();
        Json j = Json.objekt()
            .feld("id", Block.blockRegistry.getNameForObject(b))
            .feld("num", Block.getIdFromBlock(b))
            .feld(
                "klasse",
                b.getClass()
                    .getName())
            .feld("luft", m == Material.air)
            .feld("bewegung", m.blocksMovement())
            .feld("fluessig", m.isLiquid())
            .feld("ersetzbar", m.isReplaceable())
            .feld("fest", m.isSolid())
            .feld("undurchsichtig", m.isOpaque())
            .feld("ganzerWuerfel", b.isOpaqueCube())
            .feld("normalerBlock", b.renderAsNormalBlock())
            .feld("lichtdicht", b.getLightOpacity());
        try {
            World w = MinecraftServer.getServer().worldServers[0];
            ChunkCoordinates s = w.getSpawnPoint();
            AxisAlignedBB box = b.getCollisionBoundingBoxFromPool(w, s.posX, 255, s.posZ);
            j.feld("kollision", box != null);
        } catch (RuntimeException | LinkageError e) {
            j.feld("kollisionFehler", String.valueOf(e));
        }
        aus.zeile(datei(), j.fertig());
        return i < bloecke.size();
    }
}
