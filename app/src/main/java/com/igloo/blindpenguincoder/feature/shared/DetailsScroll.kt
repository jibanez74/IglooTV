package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.iglooEnterStagger

/**
 * §11.4.1: TV bring-into-view parks focus 30% down, scrolling a bottom-anchored hero's top off
 * screen (Shield), so a target inside the hero scrolls the page to the top instead.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailsScrollColumn(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    hero: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val platform = LocalBringIntoViewSpec.current
    val heroFirst = remember(scrollState, platform) { HeroFirstScroll(scrollState, platform) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides heroFirst) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
        ) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides platform) {
                Box(modifier = heroFirst.heroModifier) { hero() }
                content()
            }
        }
    }
}

/** A hero taller than the viewport can't be shown whole, so it is left to [platform]. */
@OptIn(ExperimentalFoundationApi::class)
private class HeroFirstScroll(
    private val scrollState: ScrollState,
    private val platform: BringIntoViewSpec,
) : BringIntoViewSpec {
    private var heroHeightPx by mutableFloatStateOf(0f)

    val heroModifier: Modifier = Modifier.onSizeChanged { heroHeightPx = it.height.toFloat() }

    override val scrollAnimationSpec: AnimationSpec<Float>
        get() = platform.scrollAnimationSpec

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val scrolled = scrollState.value.toFloat()
        val inHero = offset + scrolled < heroHeightPx && heroHeightPx <= containerSize
        return if (inHero) -scrolled else platform.calculateScrollDistance(offset, size, containerSize)
    }
}

@Composable
internal fun Modifier.detailsSections(): Modifier {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    return fillMaxWidth()
        .padding(bottom = IglooTheme.layout.safeAreaVertical)
        .iglooEnterStagger(entered = entered, index = 0)
}
