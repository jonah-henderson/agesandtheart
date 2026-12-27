package co.voik.agesandtheart.mixin;

import java.util.List;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * A monument moved whole takes its rooms with it, so one a book puts on land stands on the ground.
 *
 * <p><b>Why a mixin, and what was checked first.</b> A monument is one piece holding its rooms in a private list, each
 * at a place of its own worked out as the monument is made, and vanilla never moves one: {@code StructurePiece.move}
 * carries the shell and leaves the rooms at the sea bed.
 */
@Mixin(OceanMonumentPieces.MonumentBuilding.class)
public abstract class MonumentBuildingMixin extends StructurePiece {

    @Shadow
    @Final
    private List<? extends StructurePiece> childPieces;

    private MonumentBuildingMixin(StructurePieceType type, int depth, BoundingBox box) {
        super(type, depth, box);
    }

    @Override
    public void move(int dx, int dy, int dz) {
        super.move(dx, dy, dz);
        for (StructurePiece room : childPieces) room.move(dx, dy, dz);
    }
}
