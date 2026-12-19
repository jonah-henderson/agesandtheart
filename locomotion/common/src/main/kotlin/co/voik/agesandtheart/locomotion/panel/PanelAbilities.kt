package co.voik.agesandtheart.locomotion.panel

import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec

/** What the car a panel controls can do, so it carries only controls that apply: a swing lock only where the car could swing. */
data class PanelAbilities(val canSwing: Boolean) {
    companion object {
        /** A panel controlling no car yet, which might be put in any. */
        val ANY_CAR = PanelAbilities(canSwing = true)

        val STREAM_CODEC: StreamCodec<ByteBuf, PanelAbilities> = ByteBufCodecs.BOOL.map(::PanelAbilities, PanelAbilities::canSwing)
    }
}
