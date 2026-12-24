package co.voik.agesandtheart.worldgen.field

import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.age.AgeWorld
import co.voik.agesandtheart.age.FormerEasing
import co.voik.agesandtheart.age.FormerIslands
import co.voik.agesandtheart.age.FormerBareWindswept
import co.voik.agesandtheart.age.FormerUnspacedShapes
import co.voik.agesandtheart.age.FormerDepths
import co.voik.agesandtheart.age.FormerUncutSnow
import co.voik.agesandtheart.age.aspect.Sea
import co.voik.agesandtheart.age.FormerIslandWear
import co.voik.agesandtheart.age.FormerUnsaidWear
import co.voik.agesandtheart.age.FormerWear
import co.voik.agesandtheart.age.FormerUniformity
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Atmosphere
import co.voik.agesandtheart.age.aspect.Terrain
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec
import kotlin.math.abs
import kotlin.math.sqrt
import net.minecraft.core.Direction

/** How a landform changes as it is crossed, how the weather wears it, and how two landforms joined by `and` meet. */
class LandVarietyCheck : FunSpec({

    test("a stretch leaves everything at or below its pivot where it stands") {
        val column = Spans.of(-60, 120)
        val raised = column.stretchedAbove(PIVOT, 1.5)
        val lowered = column.stretchedAbove(PIVOT, 0.5)
        check(raised.ranges.single() == -60..(PIVOT + 86)) { "raised to ${raised.ranges}" }
        check(lowered.ranges.single() == -60..(PIVOT + 29)) { "lowered to ${lowered.ranges}" }
        check(Spans.of(-60, PIVOT).stretchedAbove(PIVOT, 2.0).highestSolidY == PIVOT) { "ground at the pivot moved" }
    }

    test("landmarks rise in every drawn cell, ease back to nothing, and are absent when not drawn") {
        val everyCell = Landmarks(SEED, spacing = 3000.0, radius = 500.0, boost = 2.0, chance = 1.0)
        val tallest = (-6000..6000 step 50).maxOf { x -> (-6000..6000 step 50).maxOf { z -> everyCell.factorAt(x, z) } }
        check(tallest > 2.8) { "the tallest landmark stood only $tallest times its land" }
        val share = (-6000..6000 step 97).flatMap { x -> (-6000..6000 step 89).map { z -> everyCell.factorAt(x, z) } }
            .count { it > 1.0 }.toDouble() / (124 * 135)
        check(share in 0.02..0.25) { "landmarks covered ${share * 100}% of the land" }
        val none = Landmarks(SEED, spacing = 3000.0, radius = 500.0, boost = 2.0, chance = 0.0)
        check((-6000..6000 step 101).all { x -> none.factorAt(x, x / 2) == 1.0 }) { "an undrawn landmark rose" }
    }

    test("a stretch never carries ground past its ceiling, and never lowers it to keep it under") {
        val tall = Slab(-60, CEILING - 10)
        val stretched = Exaggerated(tall, PIVOT, SEED, -7, listOf(1.0), 1.0, swing = 3.0, ceilingY = CEILING)
        for (x in -2000..2000 step 37) {
            val top = stretched.columnSpans(x, 0).highestSolidY ?: error("the column at $x emptied")
            check(top <= CEILING) { "the column at $x stands at $top, over the ceiling" }
        }
    }

    test("two reconciled grounds meet without a step, and keep their own heights away from the seam") {
        val low = Slab(-60, LOW_GROUND)
        val high = Slab(-60, HIGH_GROUND)
        val map = RegionMap(members = 2, scale = 400.0, blend = 0, originX = 0, originZ = 0, seed = SEED)
        val reconciled = Reconciled(listOf(low, high), listOf(low, high), map, WIDTH, keepsFloor = true)
        var steepest = 0
        var keptOwnHeight = 0
        for (z in -1000..1000 step 50) {
            var previous: Int? = null
            for (x in -2000..2000) {
                val spans = reconciled.columnSpans(x, z)
                val top = spans.highestSolidY ?: error("the column at $x, $z emptied")
                check(spans.ranges.first().first <= -60) { "the column at $x, $z lifted off its floor" }
                previous?.let { steepest = maxOf(steepest, abs(top - it)) }
                previous = top
                if (map.blocksFromSeamAt(x, z) > WIDTH) {
                    check(top == LOW_GROUND || top == HIGH_GROUND) { "$x, $z is far from a seam and stands at $top" }
                    keptOwnHeight++
                }
            }
        }
        check(keptOwnHeight > 0) { "no column stood far enough from a seam to keep its own height" }
        check(steepest <= STEEPEST_STEP) { "reconciled ground still steps $steepest blocks between neighbours" }
    }

    test("ground beside columns in a sea slopes to the sea floor rather than taking the shape of the columns") {
        val gentle = Slab(-60, LOW_GROUND)
        val floor = Slab(-60, SEA_FLOOR)
        val column = Box(minX = -3, minY = -60, minZ = -3, maxX = 2, maxY = HIGH_GROUND, maxZ = 2)
        val columns = Union(listOf(floor, Instanced(listOf(column), Grid(spacing = 16.0, jitter = 0.0, density = Density.uniform()), Variation.NONE, SEED)))
        val map = RegionMap(members = 2, scale = 400.0, blend = 0, originX = 0, originZ = 0, seed = SEED)
        fun steepestOnTheGentleSide(seenFromNextDoor: List<TerrainField>): Int {
            val reconciled = Reconciled(listOf(gentle, columns), listOf(gentle, columns), map, WIDTH, keepsFloor = true, seenFromNextDoor = seenFromNextDoor)
            var steepest = 0
            for (z in -1000..1000 step 50) {
                var previous: Int? = null
                for (x in -2000..2000) {
                    val behind = map.blocksBehindAt(x, z)
                    val onTheGentleSide = behind[0] <= behind[1]
                    if (!onTheGentleSide) { previous = null; continue }
                    val top = reconciled.columnSpans(x, z).highestSolidY ?: error("the column at $x, $z emptied")
                    previous?.let { steepest = maxOf(steepest, abs(top - it)) }
                    previous = top
                }
            }
            return steepest
        }
        val asColumns = steepestOnTheGentleSide(emptyList())
        val asItsFloor = steepestOnTheGentleSide(listOf(gentle, floor))
        check(asColumns > STEEPEST_STEP) { "read as itself, the columns did not shape the ground beside them ($asColumns): the check proves nothing" }
        check(asItsFloor <= STEEPEST_STEP) { "read as its sea floor, the ground beside the columns still steps $asItsFloor blocks" }
    }

    test("gullies cut steep ground, never level ground, and never below their floor") {
        val level = Slab(-60, LOW_GROUND)
        val flatGullied = Gullied(level, SEED, depth = 8.0, cellBlocks = 40.0, floorY = PIVOT)
        for (x in -200..200 step 7) for (z in -200..200 step 7) {
            check(flatGullied.columnSpans(x, z).ranges == level.columnSpans(x, z).ranges) { "level ground at $x, $z was cut" }
        }
        val peak = Union(listOf(Slab(-60, PIVOT), Cone(0, 0, baseRadius = 120.0, baseY = PIVOT, tipY = PIVOT + 120)))
        val steepGullied = Gullied(peak, SEED, depth = 8.0, cellBlocks = 40.0, floorY = PIVOT)
        var cut = 0
        for (x in -110..110 step 3) for (z in -110..110 step 3) {
            val before = peak.columnSpans(x, z).highestSolidY ?: continue
            val after = steepGullied.columnSpans(x, z).highestSolidY ?: error("the column at $x, $z emptied")
            check(after >= minOf(before, PIVOT)) { "a gully at $x, $z cut to $after, under the floor" }
            if (after < before) cut++
        }
        check(cut > 0) { "a cone's flanks took no gully" }
    }

    test("scree piles at the foot of a face, and nowhere else") {
        // A mesa a hundred blocks across, standing seventy-six over level ground.
        val mesa = Union(listOf(Slab(-60, LOW_GROUND), Cylinder(Direction.Axis.Y, 0, HIGH_GROUND / 2, 0, MESA_RADIUS, HIGH_GROUND / 2.0)))
        val screed = Scree(mesa, SEED, share = 0.3, deepest = 10.0, floorY = PIVOT)
        var piled = 0
        for (x in -200..200 step 3) for (z in -200..200 step 3) {
            val before = mesa.columnSpans(x, z).highestSolidY ?: continue
            val after = screed.columnSpans(x, z).highestSolidY ?: error("the column at $x, $z emptied")
            val fromCentre = sqrt((x * x + z * z).toDouble())
            check(after >= before) { "scree at $x, $z lowered the ground to $after" }
            if (fromCentre < MESA_RADIUS - 1) check(after == before) { "scree climbed onto the mesa at $x, $z" }
            if (fromCentre > MESA_RADIUS + SCREE_REACH) check(after == before) { "scree lay out on the plain at $x, $z" }
            if (after > before) piled++
        }
        check(piled > 0) { "no scree lay at the mesa's foot" }
        check(Scree(Slab(-60, LOW_GROUND), SEED, 0.3, 10.0, PIVOT).columnSpans(5, 5).highestSolidY == LOW_GROUND) { "level ground took scree" }
    }

    test("terraces draw a slope to treads within a step of it, and leave the land outside them alone") {
        val slope = Union(listOf(Slab(-60, PIVOT), Cone(0, 0, baseRadius = 400.0, baseY = PIVOT, tipY = PIVOT + 200)))
        val everywhere = Terraced(slope, SEED, stepHeight = STEP, share = 1.0, floorY = PIVOT)
        val tops = mutableMapOf<Int, Int>()
        for (x in -390..390 step 5) for (z in -390..390 step 5) {
            val before = slope.columnSpans(x, z).highestSolidY ?: continue
            val after = everywhere.columnSpans(x, z).highestSolidY ?: error("the column at $x, $z emptied")
            check(abs(after - before) <= STEP) { "the column at $x, $z moved from $before to $after, more than a step" }
            check(after >= PIVOT) { "a terrace at $x, $z cut under the floor" }
            tops.merge(after - PIVOT, 1, Int::plus)
        }
        val onATread = tops.filterKeys { it % STEP.toInt() == 0 }.values.sum()
        check(onATread > tops.values.sum() / 2) { "only $onATread of ${tops.values.sum()} columns stand on a tread" }
        val nowhere = Terraced(slope, SEED, stepHeight = STEP, share = 0.0, floorY = PIVOT)
        for (x in -390..390 step 37) check(nowhere.columnSpans(x, 11).ranges == slope.columnSpans(x, 11).ranges) { "untouched ground at $x moved" }
    }

    test("undercuts notch the foot of a face under a cap, and nothing else") {
        val mesa = Union(listOf(Slab(-60, LOW_GROUND), Cylinder(Direction.Axis.Y, 0, HIGH_GROUND / 2, 0, MESA_RADIUS, HIGH_GROUND / 2.0)))
        val undercut = Undercut(mesa, SEED, depth = NOTCH_DEPTH, height = NOTCH_HEIGHT, floorY = PIVOT)
        var notched = 0
        for (x in -200..200 step 2) for (z in -200..200 step 2) {
            val before = mesa.columnSpans(x, z)
            val after = undercut.columnSpans(x, z)
            if (after.ranges == before.ranges) continue
            val fromCentre = sqrt((x * x + z * z).toDouble())
            check(fromCentre in (MESA_RADIUS - NOTCH_DEPTH - 1)..MESA_RADIUS) { "a notch at $x, $z is not at the mesa's edge" }
            check(after.highestSolidY == before.highestSolidY) { "the cap at $x, $z did not stand" }
            val notch = (LOW_GROUND + 1)..(LOW_GROUND + NOTCH_HEIGHT.toInt())
            check(notch.none(after::contains) && (after.ranges.first().last == LOW_GROUND)) { "the notch at $x, $z is ${after.ranges}" }
            notched++
        }
        check(notched > 0) { "the mesa's foot took no notch" }
    }

    test("the wear leaves the ground under a landform's own water alone, and eases in above it") {
        val peak = Union(listOf(Slab(-60, PIVOT), Cone(0, 0, baseRadius = 120.0, baseY = PIVOT, tipY = PIVOT + 120)))
        val worn = Gullied(peak, SEED, depth = 8.0, cellBlocks = 40.0, floorY = PIVOT)
        val water = Slab(-60, RIVER_SURFACE)
        val banked = Banked(worn, peak, water, BANK_EASING)
        var wornAboveTheBanks = 0
        for (x in -110..110 step 3) for (z in -110..110 step 3) {
            val before = peak.columnSpans(x, z).highestSolidY ?: continue
            val after = banked.columnSpans(x, z).highestSolidY ?: error("the column at $x, $z emptied")
            if (before <= RIVER_SURFACE) check(after == before) { "ground under the water at $x, $z moved from $before to $after" }
            else check(after > RIVER_SURFACE) { "the bank at $x, $z was cut from $before to $after, into the water" }
            val wornTop = worn.columnSpans(x, z).highestSolidY ?: continue
            if (before >= RIVER_SURFACE + BANK_EASING && wornTop > RIVER_SURFACE) {
                check(after == wornTop) { "ground well above the water at $x, $z was held" }
                if (after < before) wornAboveTheBanks++
            }
        }
        check(wornAboveTheBanks > 0) { "nothing above the banks was worn" }
        val dry = Banked(worn, peak, Union(emptyList()), BANK_EASING)
        for (x in -110..110 step 9) check(dry.columnSpans(x, 7).ranges == worn.columnSpans(x, 7).ranges) { "dry ground at $x was held" }
    }

    test("an Age written while pillars and pyramids were read as themselves next door keeps reading them so") {
        fun read(version: Int, terrains: List<Terrain>): AgeComposition {
            val recipe = AgeRecipe(AgeWorld.Composed(AgeComposition(terrains = terrains)), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        val last = FormerEasing.LAST_GENERATOR_OF_THE_FORMER_EASING
        val mixed = listOf(Terrain.HILLS, Terrain.PILLARS)
        check(read(last, mixed).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_EASING)) { "the old Age's pillars were read as their sea floor" }
        check(!read(last + 1, mixed).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_EASING)) { "a new Age's pillars were read as themselves" }
        check(!read(last, listOf(Terrain.HILLS, Terrain.ERODED)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_EASING)) {
            "an old Age with neither pillars nor pyramids was marked"
        }
    }

    test("an Age with islands written before they sank into their lagoons keeps its islands as they were") {
        fun read(version: Int, terrains: List<Terrain>): AgeComposition {
            val recipe = AgeRecipe(AgeWorld.Composed(AgeComposition(terrains = terrains)), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        val last = FormerIslands.LAST_GENERATOR_OF_THE_FORMER_ISLANDS
        for (islands in listOf(Terrain.ISLANDS, Terrain.ISLE)) {
            check(read(last, listOf(islands)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_ISLANDS)) { "the old Age's $islands were aged anew" }
            check(!read(last + 1, listOf(islands)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_ISLANDS)) { "a new Age's $islands were aged as before" }
        }
        check(!read(last, listOf(Terrain.HILLS)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_ISLANDS)) { "an old Age with no islands was marked" }
    }

    test("an Age with islands written before every stage could be met unasked keeps its young islands") {
        fun read(version: Int, terrains: List<Terrain>): AgeComposition {
            val recipe = AgeRecipe(AgeWorld.Composed(AgeComposition(terrains = terrains)), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        val last = FormerIslandWear.LAST_GENERATOR_OF_THE_FORMER_ISLAND_WEAR
        for (islands in listOf(Terrain.ISLANDS, Terrain.ISLE)) {
            check(read(last, listOf(islands)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_ISLAND_WEAR)) { "the old Age's $islands were aged anew" }
            check(!read(last + 1, listOf(islands)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_ISLAND_WEAR)) { "a new Age's $islands kept the old wear" }
        }
        check(!read(last, listOf(Terrain.HILLS)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_ISLAND_WEAR)) { "an old Age with no islands was marked" }
    }

    test("windswept land written before it brought pedestal rocks stays bare") {
        fun read(version: Int, terrains: List<Terrain>): AgeComposition {
            val recipe = AgeRecipe(AgeWorld.Composed(AgeComposition(terrains = terrains)), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        val last = FormerBareWindswept.LAST_GENERATOR_OF_BARE_WINDSWEPT_LAND
        check(read(last, listOf(Terrain.YARDANGS)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_BARE_WINDSWEPT)) { "the old windswept Age grew pedestals" }
        check(!read(last + 1, listOf(Terrain.YARDANGS)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_BARE_WINDSWEPT)) { "a new windswept Age stood bare" }
        check(!read(last, listOf(Terrain.HILLS)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_BARE_WINDSWEPT)) { "an old Age with no windswept land was marked" }
    }

    test("a geometric landform written before its shapes took a spacing keeps them as far apart as they were") {
        fun read(version: Int, terrains: List<Terrain>): AgeComposition {
            val recipe = AgeRecipe(AgeWorld.Composed(AgeComposition(terrains = terrains)), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        val last = FormerUnspacedShapes.LAST_GENERATOR_OF_UNSPACED_SHAPES
        check(read(last, listOf(Terrain.GEOMETRIC)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_UNSPACED_SHAPES)) { "the old geometric Age was spaced anew" }
        check(!read(last + 1, listOf(Terrain.GEOMETRIC)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_UNSPACED_SHAPES)) { "a new geometric Age kept the old spacing" }
        check(!read(last, listOf(Terrain.HILLS)).anyMemberSays(Aspect.TERRAIN, Terrain.FORMER_UNSPACED_SHAPES)) { "an old Age with no geometric land was marked" }
    }

    test("an Age with a wind written before the wind cut the snow keeps its snow smooth") {
        fun read(version: Int, windy: Boolean): AgeComposition {
            val still = AgeComposition(terrains = listOf(Terrain.HILLS))
            val composition = if (windy) still.withOptions(Aspect.AIR, Atmosphere.WIND.name, listOf("0.5")) else still
            val recipe = AgeRecipe(AgeWorld.Composed(composition), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        val last = FormerUncutSnow.LAST_GENERATOR_OF_UNCUT_SNOW
        check(read(last, windy = true).optionsFor(Aspect.AIR).isTrue(Atmosphere.FORMER_UNCUT_SNOW)) { "the old windy Age cut its snow" }
        check(!read(last + 1, windy = true).optionsFor(Aspect.AIR).isTrue(Atmosphere.FORMER_UNCUT_SNOW)) { "a new windy Age kept its snow smooth" }
        check(!read(last, windy = false).optionsFor(Aspect.AIR).isTrue(Atmosphere.FORMER_UNCUT_SNOW)) { "an old Age with no wind was marked" }
    }

    test("a deep sea written before generator 32 stands where its depth drew it, and a new one at its full height") {
        fun raiseIn(version: Int): Int {
            val deep = AgeComposition(terrains = listOf(Terrain.HILLS)).withOptions(Aspect.SEA, Sea.DEPTH.name, listOf("0.85..0.85"))
            val recipe = AgeRecipe(AgeWorld.Composed(deep), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            val read = AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
            return Sea.raiseOverOurRock(read.optionsFor(Aspect.SEA), SEED)
        }
        val last = FormerDepths.LAST_GENERATOR_OF_THE_FORMER_DEPTHS
        check(raiseIn(last) == Sea.ABYSSAL_RAISE) { "the old Age's sea moved to ${raiseIn(last)} blocks up" }
        check(raiseIn(last + 1) > Sea.ABYSSAL_RAISE) { "a new Age's deep sea still stands only as far up as its depth drew" }
    }

    test("an Age written before the banks were held still wears through them, and a new one does not") {
        fun read(version: Int): AgeComposition {
            val recipe = AgeRecipe(AgeWorld.Composed(AgeComposition(terrains = listOf(Terrain.RIVERLANDS))), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        check(read(FormerWear.LAST_GENERATOR_OF_THE_FORMER_WEAR).optionsFor(Aspect.TERRAIN, 0).isTrue(Terrain.FORMER_WEAR)) {
            "the old Age's banks were held"
        }
        check(!read(FormerWear.LAST_GENERATOR_OF_THE_FORMER_WEAR + 1).optionsFor(Aspect.TERRAIN, 0).isTrue(Terrain.FORMER_WEAR)) {
            "a new Age wears through its banks"
        }
    }

    test("an Age written while unsaid land was worn keeps its wear, and a new one is smooth") {
        fun read(version: Int): AgeComposition {
            val recipe = AgeRecipe(AgeWorld.Composed(AgeComposition(terrains = listOf(Terrain.ERODED))), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        val last = FormerUnsaidWear.LAST_GENERATOR_OF_THE_UNSAID_WEAR
        check(read(last).optionsFor(Aspect.TERRAIN, 0).isTrue(Terrain.FORMER_UNSAID_WEAR)) { "the old Age lost its wear" }
        check(!read(last + 1).optionsFor(Aspect.TERRAIN, 0).isTrue(Terrain.FORMER_UNSAID_WEAR)) { "a new Age was worn unsaid" }
        check(read(last).optionsFor(Aspect.TERRAIN, 0).isTrue(Terrain.FORMER_CAVES)) { "the old Age's caves moved onto the grid" }
        check(!read(last + 1).optionsFor(Aspect.TERRAIN, 0).isTrue(Terrain.FORMER_CAVES)) { "a new Age's caves were not gridded" }
    }

    test("wear swings from place to place about its mean, and none wears nothing") {
        val swinging = Wear(SEED, mean = 1.0, spread = 0.8)
        val readings = (-5000..5000 step 97).flatMap { x -> (-5000..5000 step 89).map { z -> swinging.at(x, z) } }
        check(readings.min() < 0.5 && readings.max() > 1.5) { "the wear only ran ${readings.min()}..${readings.max()}" }
        check(readings.all { it in 0.0..Wear.MOST }) { "the wear left its bounds" }
        check(Wear(SEED, mean = 1.3, spread = 0.0).at(123, -456) == 1.3) { "even wear varied" }
        val peak = Union(listOf(Slab(-60, PIVOT), Cone(0, 0, baseRadius = 120.0, baseY = PIVOT, tipY = PIVOT + 120)))
        val unworn = Wear(SEED, mean = 0.0, spread = 1.0)
        for (x in -110..110 step 9) for (z in -110..110 step 9) {
            val gullied = Gullied(peak, SEED, depth = 8.0, cellBlocks = 40.0, floorY = PIVOT, wear = unworn)
            check(gullied.columnSpans(x, z).ranges == peak.columnSpans(x, z).ranges) { "unworn ground at $x, $z was gullied" }
        }
    }

    test("instances follow the wear from their freshest template to their most worn, and draw as before without it") {
        fun pillar(height: Int) = Cylinder(Direction.Axis.Y, 0, LOW_GROUND + height / 2, 0, radius = 4.0, halfLength = height / 2.0)
        val templates = listOf(pillar(FRESH_PILLAR), pillar(WORN_PILLAR))
        val layout = Scatter(cellSize = 40.0, leastPerCell = 1, mostPerCell = 1, density = Density(1.0, 1.0, 1.0))
        fun heightsUnder(wear: Wear?): Set<Int> {
            val field = Instanced(templates, layout, Variation.NONE, SEED, wornBy = wear)
            return (-400..400 step 2).flatMap { x -> (-400..400 step 2).mapNotNull { z -> field.columnSpans(x, z).highestSolidY } }
                .map { it - LOW_GROUND }.toSet()
        }
        check(heightsUnder(Wear(SEED, mean = 0.0, spread = 0.0)) == setOf(FRESH_PILLAR)) { "unworn ground drew a worn template" }
        check(heightsUnder(Wear(SEED, mean = Wear.MOST, spread = 0.0)) == setOf(WORN_PILLAR)) { "the most worn ground drew a fresh one" }
        check(heightsUnder(Wear.EVEN) == setOf(FRESH_PILLAR, WORN_PILLAR)) { "the ordinary wear drew only one kind" }
        val before = Instanced(templates, layout, Variation.NONE, SEED)
        val encoded = TerrainField.CODEC.encodeStart(JsonOps.INSTANCE, before).getOrThrow()
        check(!encoded.toString().contains("worn_by")) { "a field with no wear wrote one" }
    }

    test("an Age written before variety stays the same everywhere and unworn, and a new one does not") {
        fun read(version: Int): AgeComposition {
            val recipe = AgeRecipe(AgeWorld.Composed(AgeComposition(terrains = listOf(Terrain.CLIFFS))), seed = SEED, generatorVersion = version)
            val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, recipe).getOrThrow()
            return AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        }
        val former = read(FormerUniformity.LAST_GENERATOR_BEFORE_VARIETY).optionsFor(Aspect.TERRAIN, 0)
        val current = read(FormerUniformity.LAST_GENERATOR_BEFORE_VARIETY + 1).optionsFor(Aspect.TERRAIN, 0)
        check(former.steer(Terrain.VARIETY, SEED) == -1.0) { "the old Age's variety reads ${former.steer(Terrain.VARIETY, SEED)}" }
        check(current.steer(Terrain.VARIETY, SEED) == null) { "a new Age's variety was pinned" }
        check(former.isTrue(Terrain.FORMER_LAND)) { "the old Age was not kept unworn" }
        check(!current.isTrue(Terrain.FORMER_LAND)) { "a new Age was kept unworn" }
    }
})

private const val SEED = 4242L
private const val PIVOT = 63
private const val CEILING = 296
private const val LOW_GROUND = 64
private const val HIGH_GROUND = 140

/** The floor of a sea columns stand in, under the low ground. */
private const val SEA_FLOOR = 43
private const val WIDTH = 96.0
private const val MESA_RADIUS = 100.0
private const val STEP = 7.0
private const val NOTCH_DEPTH = 3.0
private const val NOTCH_HEIGHT = 4.0
private const val FRESH_PILLAR = 10
private const val WORN_PILLAR = 20
private const val RIVER_SURFACE = PIVOT + 30
private const val BANK_EASING = 8.0

/** As far out as scree ten deep, falling at its angle of rest, can reach past the grid point at a face's foot. */
private const val SCREE_REACH = 32.0

/** A reconciled seam eases seventy-six blocks over about two widths; a sheared one would step all of them at once. */
private const val STEEPEST_STEP = 4
