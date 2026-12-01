package co.voik.agesandtheart.client

import co.voik.ephemeris.client.EntitySwirls
import co.voik.agesandtheart.AgeClientLook
import co.voik.ephemeris.client.AuroraPainter
import co.voik.ephemeris.client.CameraShake
import co.voik.ephemeris.client.LevelRendering

/**
 * What the Art adds to a level's air, over and above what Ephemeris already draws.
 *
 * **The suns, moons, stars and cloud decks are gone from here entirely** — Ephemeris registers painters of
 * its own for those, reading the same `SkySpec` the server sent. What is left is the one thing no library
 * could have: an Age's air, and what its wounds do to it.
 *
 * Registered once rather than per dimension, because an Age is made at runtime and its look changes when
 * its book is rewritten, and neither can be expressed by registering against a dimension key.
 */
object AgeLooks {

    /** Called from each loader's client entrypoint — the one place that knows a client exists. */
    fun register() {
        // **What this machine will draw, which is ours to decide and the library's to obey.** Read afresh
        // each frame rather than set once, so turning it down in a settings screen takes effect at once.
        AuroraPainter.mostCurtainsDrawn = { AgeClientLook.maxAuroras.get() }

        // A meteor storm's first thirty seconds, which are the sky and nothing else. An overlay rather
        // than a sky of our own, so an Age keeps whatever sun and stars it was written with underneath.
        MeteorSky.register()
        // Tears in an Age's sky, likewise an overlay — see [TornSky].
        TornSky.register()
        // An asteroid's end, likewise — see [ImpactSky] — and the ground and air shaking under it.
        ImpactSky.register()
        SupernovaSky.register()
        CameraShake.shakenBy(Impacts::shake)

        // A creature its Age wrote charged, wrapped in a charged creeper's swirl — see [ChargedCreaturesSeen].
        EntitySwirls.drawWhere(ChargedCreaturesSeen::isCharged)

        // A palm beach's sunset stands taller, in vanilla's sky and in ephemeris's alike — see [PalmDusk].
        LevelRendering.horizonHeight(PalmDusk::standsTaller)

        // The Age's own air first, then what its wounds do to it — corruption darkens whatever was there
        // rather than being blended into it, so a lurid sky still goes black at the throat of a tear.
        LevelRendering.environment { level, layers ->
            // Outermost, so a column blinds whatever the Age and its wounds had already made of the air.
            // The storm sits under it and over the rest: a blizzard shortens the view of whatever the Age
            // was painting, and a column standing in one still blinds you outright.
            Engulfing.paint(
                level,
                // An asteroid's end over everything else in the air: the world is ending — see [ImpactAir].
                ImpactAir.paint(
                    level,
                    // A tornado's funnel is lit as the lightning in it flashes, over whatever else lights the place.
                    TornadoLight.paint(
                        level,
                        // Over everything but a column: it reads the open sky's air through every painter under it.
                        HallSkylight.paint(
                            level,
                            // A storm's violet is laid over whatever the Age and its wounds had made of the light, and a
                            // sand column standing in one still blinds you through it.
                            MeteorGlow.paint(
                                level,
                                Storms.paint(
                                    level,
                                    // A bank of fog under the storms, so a whiteout in a fog is still a whiteout.
                                    Fogs.paint(
                                        level,
                                        // A deluge greys the air under the storms and over the wounds, as a blizzard does.
                                        Downpours.paint(
                                            level,
                                            Corruption.paint(
                                                level,
                                                // Over the Age's air, because `murk` is a word about the Age's seas and an
                                                // abyss is not one of them — a clear Age still has a black abyss.
                                                // A palm beach's dusk deepens whatever sunset the Age's air already had.
                                                DeepWaterFog.paint(level, PalmDusk.paint(level, AgeAir.paint(level, layers))),
                                            ),
                                        ),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
    }
}
