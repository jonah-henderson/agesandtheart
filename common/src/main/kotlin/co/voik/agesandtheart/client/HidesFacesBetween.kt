package co.voik.agesandtheart.client

import net.minecraft.client.renderer.block.BlockAndTintGetter

/**
 * What a moving block is drawn in, where the blocks about it are really beside it: faces between them are left out as they
 * are in the world, where vanilla draws every face of a moving block.
 */
interface HidesFacesBetween : BlockAndTintGetter
