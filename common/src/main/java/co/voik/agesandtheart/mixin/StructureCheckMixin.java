package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.generation.StructurePlaces;
import java.util.Optional;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Looks for a structure where the Age's book put it ({@link StructurePlaces}), so a map, an eye of ender or
 * {@code /locate} finds a village written into the jungle.
 *
 * <p><b>Why a mixin, and what was checked first.</b> Before loading a chunk to look for a structure, vanilla asks here
 * whether one could stand there, off the structure's own biomes, in a private method no generator is asked about. One
 * put elsewhere is then never found, and the search runs out to its full reach on the server thread.
 */
@Mixin(StructureCheck.class)
public abstract class StructureCheckMixin {

    @Shadow
    @Final
    private ChunkGenerator chunkGenerator;

    @Redirect(
        method = "canCreateStructure",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/Structure;biomes()Lnet/minecraft/core/HolderSet;"
        )
    )
    private HolderSet<Biome> agesandtheart$whereItWasPut(Structure structure) {
        return StructurePlaces.everywhereItStands(chunkGenerator, structure);
    }

    @Redirect(
        method = "canCreateStructure",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/Structure;findValidGenerationPoint(Lnet/minecraft/world/level/levelgen/structure/Structure$GenerationContext;)Ljava/util/Optional;"
        )
    )
    private Optional<Structure.GenerationStub> agesandtheart$asItWasPut(Structure structure, Structure.GenerationContext context) {
        return StructurePlaces.looking(chunkGenerator, structure, () -> structure.findValidGenerationPoint(context));
    }
}
