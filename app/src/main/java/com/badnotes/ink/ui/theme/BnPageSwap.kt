package com.badnotes.ink.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import kotlin.math.roundToInt

/**
 * Swapping one page of a panel or menu for another (a long list and a short one, a colour grid and
 * the presets): a quick fade with a small slide, done on the graphics layer, while the size jumps
 * straight to the new page's. Animating the size would resize the popup window on every frame and
 * re-lay out big lists, which is what made going back to a short page drop down with a lag.
 */
fun bnPageSwap(dir: Int, slide: Float = 0.12f): ContentTransform = ContentTransform(
    fadeIn(tween(150, easing = BnMotion.Ease)) + slideInHorizontally(tween(170, easing = BnMotion.Ease)) { (it * slide * dir).roundToInt() },
    fadeOut(tween(80)),
    sizeTransform = SnapSize,
)

/** As [bnPageSwap], but the new page grows out of [fromScale] instead of sliding in. */
fun bnPageSwapScale(fromScale: Float): ContentTransform = ContentTransform(
    fadeIn(tween(150, easing = BnMotion.Ease)) + scaleIn(tween(170, easing = BnMotion.Ease), fromScale),
    fadeOut(tween(80)),
    sizeTransform = SnapSize,
)

private val SnapSize = SizeTransform(clip = true) { _, _ -> snap() }
