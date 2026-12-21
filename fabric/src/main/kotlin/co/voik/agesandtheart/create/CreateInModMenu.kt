package co.voik.agesandtheart.create

import co.voik.agesandtheart.platform.Services
import com.terraformersmc.modmenu.api.ConfigScreenFactory
import com.terraformersmc.modmenu.api.ModMenuApi

/**
 * The button on Create's entry in Mod Menu, which opens its Ponder Index ([PonderIndexButtons]) as NeoForge's Mods
 * list leads to it. Create Fly has no config screen of its own to offer there.
 *
 * Mod Menu's entrypoint, so loaded wherever Mod Menu is, with or without Create; nothing of Create's is touched unless
 * it is installed. Our own settings screen is not offered here but through Forge Config API Port, which Mod Menu still
 * takes, since this leaves ours as Mod Menu's empty default.
 */
object CreateInModMenu : ModMenuApi {
    private const val CREATE = "create"

    override fun getProvidedConfigScreenFactories(): Map<String, ConfigScreenFactory<*>> =
        if (Services.PLATFORM.isModLoaded(CREATE)) mapOf(CREATE to ConfigScreenFactory { _ -> PonderIndexButtons.open(); null })
        else emptyMap()
}
