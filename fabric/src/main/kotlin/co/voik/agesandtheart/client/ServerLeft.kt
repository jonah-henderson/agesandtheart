package co.voik.agesandtheart.client

import co.voik.ephemeris.ServerLeft

/** Has [forget] run on the client's thread each time a server is left. The companions, which cannot see Ephemeris, ask here. */
fun whenServerLeft(forget: () -> Unit) = ServerLeft.whenLeft(forget)
