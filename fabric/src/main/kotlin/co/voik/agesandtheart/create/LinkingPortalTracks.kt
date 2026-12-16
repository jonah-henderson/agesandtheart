package co.voik.agesandtheart.create

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.generation.Ages
import co.voik.agesandtheart.portal.PairedPortals
import com.zurrtum.create.Create
import com.zurrtum.create.api.contraption.train.PortalTrackProvider
import com.zurrtum.create.catnip.math.BlockFace
import com.zurrtum.create.content.trains.graph.TrackGraph
import com.zurrtum.create.content.trains.graph.TrackNode
import com.zurrtum.create.content.trains.graph.TrackNodeLocation
import com.zurrtum.create.content.trains.track.TrackBlockEntity
import com.zurrtum.create.infrastructure.packet.s2c.RemoveTrainPacket
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level

/**
 * Create's tracks laid up against a linking portal, which go on from its other end ([PairedPortals]) and take trains
 * through, as they do between a nether portal's two.
 *
 * Loaded only with Create Fly installed.
 */
object LinkingPortalTracks : MayFindNoExit {

    fun makeKnown() {
        PortalTrackProvider.REGISTRY.register(AgeContent.LINKING_PORTAL, this)
        Ages.whenDeleted(::cutOff)
    }

    /** Create takes the track up again where there is no exit, saying only that the portal is not generated yet. */
    override fun findExit(level: ServerLevel, face: BlockFace): PortalTrackProvider.Exit? =
        when (val found = PairedPortals.wayOut(level, face.connectedPos, face.face)) {
            is PairedPortals.Found.Out -> {
                val way = found.way
                PortalTrackProvider.Exit(way.end.level, BlockFace(way.opening.relative(way.heading), way.heading.opposite))
            }
            PairedPortals.Found.NothingThere -> refuse(level, face, "nothing_there")
            PairedPortals.Found.LeadsElsewhere -> refuse(level, face, "leads_elsewhere")
        }

    private fun refuse(level: ServerLevel, face: BlockFace, why: String): PortalTrackProvider.Exit? {
        val at = face.pos
        level.getNearestPlayer(at.x.toDouble(), at.y.toDouble(), at.z.toDouble(), TOLD_WITHIN, false)
            ?.sendOverlayMessage(Component.translatable("block.agesandtheart.linking_portal.$why"))
        return null
    }

    /**
     * Takes the Age [id], about to be deleted, off every railway, with the trains that are in it or part way there.
     *
     * Create keeps its railways by dimension with the Overworld, where an Age's going is not felt. A train that then went
     * through would be sending its riders to a level that is not there, which stops the server.
     */
    private fun cutOff(server: MinecraftServer, id: Identifier) {
        val age = ResourceKey.create(Registries.DIMENSION, id)
        val railways = Create.RAILWAYS
        for (train in railways.trains.values.filter { age in it.presentDimensions }) {
            Constants.LOG.info("Train '{}' goes with the Age {}", train.name.string, id)
            railways.removeTrain(train.id)
            server.playerList.broadcastAll(RemoveTrainPacket(train))
        }
        for (graph in railways.trackNetworks.values.toList()) leadingInto(graph, age).forEach { takeUp(server, it, age) }
        for (graph in railways.trackNetworks.values.toList()) forgetNodes(server, graph, age)
    }

    /** Where [graph]'s tracks in other levels go through a portal into [age]. */
    private fun leadingInto(graph: TrackGraph, age: ResourceKey<Level>): List<TrackNodeLocation> =
        nodesIn(graph, age)
            .flatMap { graph.getConnectionsFrom(it)?.keys.orEmpty() }
            .map { it.location }
            .filter { it.dimension != age }

    /** Takes up the track at [node] that is bound to one in [age], leaving it to be picked up. */
    private fun takeUp(server: MinecraftServer, node: TrackNodeLocation, age: ResourceKey<Level>) {
        val level = server.getLevel(node.dimension) ?: return
        node.allAdjacent()
            .filter { (level.getBlockEntity(it) as? TrackBlockEntity)?.boundLocation?.first == age }
            .forEach { level.destroyBlock(it, true) }
    }

    private fun nodesIn(graph: TrackGraph, level: ResourceKey<Level>): List<TrackNode> =
        graph.nodes.keys.filter { it.dimension == level }.mapNotNull { graph.locateNode(it) }

    private fun forgetNodes(server: MinecraftServer, graph: TrackGraph, age: ResourceKey<Level>) {
        val railways = Create.RAILWAYS
        val gone = nodesIn(graph, age)
        if (gone.isEmpty()) return
        for (node in gone) {
            // With no level, so that nothing is told to blocks that are going too.
            graph.removeNode(null, node.location)
            railways.sync.nodeRemoved(graph, node)
        }
        if (graph.isEmpty) {
            railways.removeGraphAndGroup(server, graph)
            railways.sync.graphRemoved(graph)
        } else {
            railways.updateSplitGraph(server.overworld(), graph)
        }
        railways.markTracksDirty()
    }

    /** As near as Create looks for somebody to tell that a track could not be laid. */
    private const val TOLD_WITHIN = 10.0
}
