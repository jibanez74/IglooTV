package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.iglooSafeArea
import com.igloo.blindpenguincoder.core.design.rememberAmbientProgress
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.iglooAuroraBackdrop

internal const val WELCOME_HEADLINE = "Welcome to Igloo"

internal const val WELCOME_INTRO =
    "Your own media library, streamed from your own server. " +
        "No accounts, no subscriptions, no cloud."

internal const val WELCOME_ACTION = "Get started"

internal data class WelcomeStep(val number: Int, val title: String, val body: String) {
    val accessibilityLabel: String
        get() = "Step $number of ${WelcomeSteps.size}. $title. $body"
}

/** Step three does not promise the picker: a single profile with no PIN skips it on first run. */
internal val WelcomeSteps = listOf(
    WelcomeStep(1, "Connect to your server", "Enter the address of your Igloo backend."),
    WelcomeStep(2, "Scan a code to sign in", "Or use your email and password."),
    WelcomeStep(3, "Everyone gets a profile", "Add more people later, with their own history."),
)

/** §11.1.0. No entrance animation: the splash covers this screen until it has settled. */
@Composable
fun WelcomeScreen(onGetStarted: () -> Unit) {
    val ambient = rememberAmbientProgress()
    val actionFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) { actionFocus.requestFocus() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .iglooAuroraBackdrop(ambient),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .iglooSafeArea(),
            verticalArrangement = Arrangement.spacedBy(
                space = IglooTheme.spacing.xl,
                alignment = Alignment.CenterVertically,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xxl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Hero(modifier = Modifier.weight(1f))
                Steps(modifier = Modifier.weight(1f))
            }

            IglooButton(
                text = WELCOME_ACTION,
                onClick = onGetStarted,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(280.dp.scaled())
                    .focusRequester(actionFocus),
            )
        }
    }
}

@Composable
private fun Hero(modifier: Modifier = Modifier) {
    val colors = IglooTheme.colors
    Column(
        modifier = modifier.semantics { isTraversalGroup = true },
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AuthBrandMark()
            IglooText(
                text = WELCOME_HEADLINE,
                style = IglooTheme.typography.display,
                color = colors.foreground,
                overflow = TextOverflow.Visible,
                modifier = Modifier.semantics { heading() },
            )
        }
        IglooText(
            text = WELCOME_INTRO,
            style = IglooTheme.typography.bodyLarge,
            color = colors.foreground,
            overflow = TextOverflow.Visible,
        )
    }
}

@Composable
private fun Steps(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.semantics { isTraversalGroup = true },
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        WelcomeSteps.forEach { step -> StepRow(step = step) }
    }
}

@Composable
private fun StepRow(step: WelcomeStep, modifier: Modifier = Modifier) {
    val colors = IglooTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = step.accessibilityLabel },
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
    ) {
        IglooText(
            text = step.number.toString(),
            style = IglooTheme.typography.titleMedium,
            color = colors.mutedForeground,
        )
        Column(verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs)) {
            IglooText(
                text = step.title,
                style = IglooTheme.typography.bodyLarge,
                color = colors.foreground,
                overflow = TextOverflow.Visible,
            )
            IglooText(
                text = step.body,
                style = IglooTheme.typography.bodyMedium,
                color = colors.foreground,
                overflow = TextOverflow.Visible,
            )
        }
    }
}
