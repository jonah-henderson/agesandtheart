package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.generation.IncongruousStructures;
import co.voik.agesandtheart.generation.StructurePlaces;
import net.minecraft.core.Holder;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A monument stands whatever surrounds it in an {@code incongruous structures} Age ({@link IncongruousStructures}), or
 * where a book put it ({@link StructurePlaces}), and one moved off its own height is still there once it is loaded.
 *
 * <p><b>Why a mixin, and what was checked first.</b> A monument asks, in its own {@code findGenerationPoint}, that
 * every biome within 29 blocks carry {@code #required_ocean_monument_surrounding} — a check of its own past the
 * biome test {@code ChunkGeneratorMixin} lifts, and the only one of its kind among vanilla's structures. No
 * loader event reaches it, and emptying the tag would move every monument in every level.
 */
@Mixin(OceanMonumentStructure.class)
public abstract class OceanMonumentStructureMixin {

    @Redirect(
        method = "findGenerationPoint",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/core/Holder;is(Lnet/minecraft/tags/TagKey;)Z")
    )
    private boolean agesandtheart$surroundedByAnything(Holder<Biome> biome, TagKey<Biome> tag) {
        return IncongruousStructures.isBuildingAnywhere() || StructurePlaces.isPutHere() || biome.is(tag);
    }

    /**
     * Vanilla rebuilds a monument's rooms from its seed when a chunk is loaded, at the one height it knows, so one stood
     * elsewhere is moved back to where it was saved.
     */
    @Inject(method = "regeneratePiecesAfterLoad", at = @At("RETURN"))
    private static void agesandtheart$stillWhereItStood(
        ChunkPos chunkPos,
        long seed,
        PiecesContainer savedPieces,
        CallbackInfoReturnable<PiecesContainer> callback
    ) {
        PiecesContainer rebuilt = callback.getReturnValue();
        if (savedPieces.isEmpty() || rebuilt.isEmpty()) return;
        int by = savedPieces.pieces().get(0).getBoundingBox().minY() - rebuilt.pieces().get(0).getBoundingBox().minY();
        if (by == 0) return;
        for (StructurePiece piece : rebuilt.pieces()) piece.move(0, by, 0);
    }
}
