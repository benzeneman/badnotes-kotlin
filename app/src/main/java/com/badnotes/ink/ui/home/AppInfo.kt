package com.badnotes.ink.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.badnotes.ink.BuildConfig
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnDialog
import com.badnotes.ink.ui.components.BnDialogAction
import com.badnotes.ink.ui.components.BnFrostedCard
import com.badnotes.ink.ui.components.BnMenuRow
import com.badnotes.ink.ui.components.BnModal
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType

/** BadNotes' about card, privacy policy and terms of use (BadNotes `AppInfo`). */
object AppInfo {
    /** Who makes BadNotes, as shown in the app. */
    const val AUTHOR = "Karan Adhikari"

    /** When the privacy policy and terms were last changed. */
    const val POLICIES_UPDATED = "26 November 2026"

    /** The version, as "v0.1.140 (140)" (with "Debug" in a debug build). */
    val info: String
        get() = listOfNotNull("v${BuildConfig.VERSION_NAME}", if (BuildConfig.DEBUG) "Debug" else null, "(${BuildConfig.VERSION_CODE})").joinToString(" ")

    /** The copyright line under the about card. */
    val copyright: String get() = "© 2026 $AUTHOR"

    val privacy = listOf(
        "Who we are" to "BadNotes is made and owned by $AUTHOR. This policy says what the app does with your data. Last updated $POLICIES_UPDATED.",
        "Your notes" to "Your notes, pictures, recordings and settings are stored on this device. BadNotes does not collect them and cannot see them. " +
            "Its only server is the one that records BadNotes Pro purchases (below), and your notes never go there.",
        "Cloud sync (optional)" to "If you sign in to Google Drive or OneDrive, your notes are copied to that account so they reach your other devices. " +
            "They stay in your account, under that provider's own terms and privacy policy. With Google Drive and OneDrive, BadNotes can only open " +
            "the files it created itself, and reads your account's email address and profile picture to show who is signed in. You can sign out at " +
            "any time; files already in your cloud stay there until you delete them. BadNotes's use and transfer of information received from Google " +
            "APIs follows the Google API Services User Data Policy, including its Limited Use requirements: the data is used only to sync your notes, " +
            "is never sold or used for advertising, and is never shared with anyone.",
        "BadNotes Pro purchases" to "When you buy BadNotes Pro, or the app checks whether you have it, the app sends the Google purchase token and a " +
            "sign-in token from your Google account to the BadNotes server at api.badnotes.space. The server reads only your account's email address " +
            "from Google, checks the purchase with Google Play, and stores your email address, the purchase token, the order number and the purchase " +
            "date, so that Pro works on every device where you sign in with that account. Payments are made through Google Play; BadNotes never sees " +
            "your card, UPI or bank details. Nothing about your notes is sent. To have this record deleted, write to the address below.",
        "Microphone" to "Used only while you record audio in a note or use voice typing. Recordings stay in your note. Voice typing uses your device's own speech service.",
        "Camera and files" to "The camera is used only when you scan a page or add a photo, and files only when you pick them to import or export. Nothing is sent anywhere by BadNotes.",
        "Handwriting search" to "Your handwriting is read on this device. The reading models are downloaded once from Google.",
        "Crash reports and analytics" to "None. BadNotes does not send crash reports, usage statistics or any other data about you or your device to anyone.",
        "Children" to "BadNotes does not knowingly collect anything from anyone, children included.",
        "Changes and questions" to "If this policy changes, the new version is shown here with its date. Questions: write to badnotes.co@gmail.com or see badnotes.space.",
    )

    val terms = listOf(
        "Agreement" to "BadNotes is made and owned by $AUTHOR. By using the app you agree to these terms. If you do not, please do not use it. Last updated $POLICIES_UPDATED.",
        "Your content" to "Everything you write, draw, record or import is yours. BadNotes only keeps it for you on your device, and in your own cloud account " +
            "if you turn sync on. You are responsible for what you put in your notes.",
        "Using the app" to "BadNotes has a free version and a paid one, BadNotes Pro. Please do not use it to break the law, to harm others, or to try to " +
            "damage, copy or reverse-engineer it.",
        "BadNotes Pro" to "BadNotes Pro is a one-time purchase made through Google Play. It belongs to the Google account you are signed in with in BadNotes " +
            "when you buy it, and works on every device where you sign in with that account, for as long as BadNotes is offered. If you change or close " +
            "that Google account, Pro does not move to another one. Refunds follow Google Play's refund policy: you can ask Google Play for a refund " +
            "within 48 hours of buying, and after that you can write to badnotes.co@gmail.com. If a purchase is refunded or charged back, Pro is turned " +
            "off. Everything you made stays yours and keeps opening, editing and exporting; only the Pro features stop.",
        "Backups" to "Notes live on your device. Keep your own backups (the app can back up to your Google Drive, or you can export), because a lost, " +
            "wiped or broken device can lose them, and so can a bug.",
        "Third-party services" to "Cloud sync, voice typing and handwriting models are provided by others (Google or Microsoft). Their own terms apply " +
            "when you use them, and BadNotes is not responsible for them.",
        "No warranty" to "BadNotes is provided \"as is\", without any promise that it will be always available, error-free or fit for a particular " +
            "purpose. To the fullest extent the law allows, BadNotes and its owners are not liable for any loss or damage, including lost notes, " +
            "that comes from using it.",
        "Licence" to "BadNotes is proprietary software. You may not copy, modify or redistribute it. It uses third-party open-source components, each under its own licence.",
        "Changes" to "These terms may change. The new version is shown here with its date, and using BadNotes after that means you accept it.",
    )
}

/**
 * The about card (BadNotes `AppInfo.show`): the app's icon and name side by side, the version
 * pill, the privacy policy and terms, and the © line with Done.
 */
@Composable
fun AppInfoDialog(visible: Boolean, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    var policy by remember { mutableStateOf<Pair<String, List<Pair<String, String>>>?>(null) }
    BnModal(visible, onDismiss, true, Alignment.Center) { shown ->
        AnimatedVisibility(
            shown,
            enter = fadeIn(BnMotion.normal()) + scaleIn(BnMotion.normal(), BnMotion.POPOVER_START_SCALE),
            exit = fadeOut(BnMotion.fast()) + scaleOut(BnMotion.fast(), BnMotion.POPOVER_START_SCALE),
        ) {
            BnFrostedCard(Modifier.padding(24.dp).widthIn(max = 400.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BnLogo(64.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("BadNotes", style = BnType.title.copy(color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Bold))
                        Spacer(Modifier.height(2.dp))
                        Text("by ${AppInfo.AUTHOR}", style = BnType.bodyLarge.copy(color = c.text2))
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Version ${AppInfo.info}",
                            Modifier.background(c.accentTint, RoundedCornerShape(999.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                            style = BnType.caption.copy(color = c.accentStrong, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                Spacer(Modifier.height(6.dp))
                BnMenuRow("Privacy policy", { policy = "Privacy policy" to AppInfo.privacy }, icon = Lucide.Lock)
                BnMenuRow("Terms of use", { policy = "Terms of use" to AppInfo.terms }, icon = Lucide.FileText)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(AppInfo.copyright, Modifier.weight(1f), style = BnType.caption.copy(color = c.faint))
                    BnButton("Done", onDismiss, kind = BnButtonKind.Primary)
                }
            }
        }
    }
    policy?.let { (title, parts) ->
        val screenH = LocalConfiguration.current.screenHeightDp.dp
        BnDialog(
            visible = true, title = title, onDismiss = { policy = null }, width = 460.dp,
            actions = listOf(BnDialogAction("Close", primary = true) { policy = null }),
        ) {
            Column(Modifier.heightIn(max = screenH * 0.6f).verticalScroll(rememberScrollState())) {
                for ((heading, text) in parts) {
                    Text(heading, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                    Spacer(Modifier.height(3.dp))
                    Text(text, style = BnType.body.copy(color = c.text2, fontWeight = FontWeight.Normal, lineHeight = 1.45.em))
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
}
