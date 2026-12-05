package com.badnotes.ink.ui.pro

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.badnotes.ink.pro.Pro
import com.badnotes.ink.pro.ProBilling
import com.badnotes.ink.pro.ProBuyStep
import com.badnotes.ink.pro.ProFeature
import com.badnotes.ink.pro.ProPaywall
import com.badnotes.ink.sync.CloudSync
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnCard
import com.badnotes.ink.ui.components.BnFrostedCard
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnModal
import com.badnotes.ink.ui.components.BnSheet
import com.badnotes.ink.ui.components.BnToggleRow
import com.badnotes.ink.ui.home.BnLogo
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.launch

/** What BadNotes Pro gives (the old app's paywall rows, without automatic sync: sync is free here). */
private val Benefits: List<Triple<ImageVector, String, String>> = listOf(
    Triple(Lucide.Notebook, "Unlimited notebooks", "Plus unlimited whiteboards and PDFs of any size"),
    Triple(Lucide.Palette, "Every cover, colour, tape and font", "All cover designs, more colours, your own tapes and fonts"),
    Triple(Lucide.Lock, "Lock notes and save templates", "Keep private notes locked; reuse your own pages"),
    Triple(Lucide.History, "Version history", "Go back to an earlier copy of a note"),
    Triple(Lucide.Mic, "Real-time reveal and Spotlight", "Watch your writing replay with your recordings"),
)

private const val TERMS_URL = "https://badnotes.space/tos"
private const val PRIVACY_URL = "https://badnotes.space/policy"

private fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun open(c: Context, url: String) {
    runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * The paywall, over everything, whenever [ProPaywall.show] asks for it: a sheet from the bottom on a
 * phone, a dialog in the middle on a tablet (same content). Put once at the app's root.
 */
@Composable
fun ProPaywallHost() {
    val request by ProPaywall.request.collectAsState()
    var reason by remember { mutableStateOf(ProFeature.UPGRADE) }
    LaunchedEffect(request) {
        request?.let {
            reason = it
            ProBilling.resetForPaywall()
            ProBilling.loadProduct()
        }
    }
    val visible = request != null
    val wide = LocalConfiguration.current.screenWidthDp >= 700
    if (wide) {
        BnModal(visible, ProPaywall::dismiss, true, Alignment.Center) { shown ->
            AnimatedVisibility(
                shown,
                enter = fadeIn(BnMotion.normal()) + scaleIn(BnMotion.normal(), BnMotion.POPOVER_START_SCALE),
                exit = fadeOut(BnMotion.fast()) + scaleOut(BnMotion.fast(), BnMotion.POPOVER_START_SCALE),
            ) {
                BnFrostedCard(Modifier.padding(24.dp).widthIn(max = 440.dp).fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    Paywall(reason, Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp - 48).dp))
                }
            }
        }
    } else {
        BnSheet(visible, ProPaywall::dismiss) {
            Paywall(reason, Modifier.navigationBarsPadding())
        }
    }
}

/** The paywall's content: what Pro gives and the button that buys it; then a short welcome. */
@Composable
private fun Paywall(reason: ProFeature, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val step by ProBilling.step.collectAsState()
    val message by ProBilling.message.collectAsState()
    val price by ProBilling.price.collectAsState()
    val pro by Pro.isPro.collectAsState()
    val email by CloudSync.email.collectAsState()
    var signing by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }

    /** Signed in: maybe bought on another device already; else Google Play's sheet. */
    fun afterSignIn() {
        scope.launch {
            val a = context.activity() ?: return@launch
            Pro.refresh(context, force = true)
            if (Pro.has) return@launch
            ProBilling.buy(a)
        }
    }
    val googleScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        scope.launch {
            val out = CloudSync.finishSignIn(context, r.data)
            signing = false
            if (out is CloudSync.SignIn.Done) afterSignIn()
            else signInError = (out as? CloudSync.SignIn.Failed)?.message?.takeUnless { it.contains("cancelled") }
        }
    }
    fun getPro() {
        signInError = null
        if (Pro.account != null) {
            context.activity()?.let { ProBilling.buy(it) }
            return
        }
        // Pro belongs to the Google account: sign in first (the same sign-in as cloud sync)
        if (signing) return
        signing = true
        scope.launch {
            when (val out = CloudSync.beginSignIn(context)) {
                is CloudSync.SignIn.NeedsUi -> {
                    val opened = runCatching { googleScreen.launch(IntentSenderRequest.Builder(out.intent).build()) }.isSuccess
                    if (!opened) { signing = false; signInError = "Could not open Google sign-in" }
                }
                is CloudSync.SignIn.Done -> { signing = false; afterSignIn() }
                is CloudSync.SignIn.Failed -> { signing = false; signInError = out.message }
            }
        }
    }

    val done = step == ProBuyStep.DONE || (pro && step != ProBuyStep.IDLE)
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp)) {
        AnimatedContent(done, transitionSpec = { fadeIn(BnMotion.normal()) togetherWith fadeOut(BnMotion.fast()) }, label = "paywall") { welcome ->
            Column(Modifier.fillMaxWidth()) {
                if (welcome) Welcome(email) else Offer(
                    reason = reason, step = step, price = price, email = email, busy = signing || step == ProBuyStep.BUYING || step == ProBuyStep.ACTIVATING,
                    note = signInError ?: message.takeIf { step == ProBuyStep.PENDING || step == ProBuyStep.WAITING || step == ProBuyStep.FAILED },
                    failed = signInError != null || step == ProBuyStep.FAILED,
                    onGetPro = ::getPro,
                    onRestore = { signInError = null; ProBilling.restore(context) },
                )
            }
        }
        if (Pro.devBuild) {
            val dev by Pro.devUnlock.collectAsState()
            Spacer(Modifier.height(8.dp))
            BnToggleRow("Developer: unlock Pro on this device", dev, { Pro.setDevUnlock(context, it) })
        }
    }
}

@Composable
private fun CloseRow(leading: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        leading()
        Spacer(Modifier.weight(1f))
        BnIconButton(Lucide.X, "Close", ProPaywall::dismiss, size = 32.dp, iconSize = 18.dp)
    }
}

@Composable
private fun ColumnScope.Welcome(email: String?) {
    val c = BnTheme.colors
    CloseRow()
    Box(Modifier.align(Alignment.CenterHorizontally).size(64.dp).clip(CircleShape).background(c.successTint), contentAlignment = Alignment.Center) {
        Icon(Lucide.Check, null, Modifier.size(32.dp), tint = c.success)
    }
    Spacer(Modifier.height(18.dp))
    Text("Welcome to BadNotes Pro", Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = BnType.title.copy(color = c.text))
    Spacer(Modifier.height(8.dp))
    Text(
        "Everything is unlocked. Sign in with ${email ?: "this Google account"} on your other devices and Pro is there too.",
        Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal, lineHeight = BnType.body.fontSize * 1.45f),
    )
    Spacer(Modifier.height(24.dp))
    BnButton("Start", ProPaywall::dismiss, kind = BnButtonKind.Primary, expand = true, height = 46.dp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.Offer(
    reason: ProFeature, step: ProBuyStep, price: String?, email: String?, busy: Boolean,
    note: String?, failed: Boolean, onGetPro: () -> Unit, onRestore: () -> Unit,
) {
    val c = BnTheme.colors
    val context = LocalContext.current
    CloseRow { BnLogo(40.dp) }
    Spacer(Modifier.height(16.dp))
    if (reason != ProFeature.UPGRADE) {
        Text(reason.reason, Modifier.padding(bottom = 8.dp), style = BnType.caption.copy(color = c.highlightText, fontWeight = FontWeight.SemiBold))
    }
    Text("BadNotes Pro", style = BnType.display.copy(color = c.text))
    Spacer(Modifier.height(4.dp))
    Text("Pay once. Yours forever.", style = BnType.bodyLarge.copy(color = c.muted, fontWeight = FontWeight.Normal))
    Spacer(Modifier.height(20.dp))
    for ((icon, title, caption) in Benefits) {
        Row(Modifier.padding(bottom = 14.dp)) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(BnRadius.control)).background(c.accentTint)
                    .border(1.dp, c.accentTintBorder, RoundedCornerShape(BnRadius.control)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, Modifier.size(16.dp), tint = c.accentStrong) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Spacer(Modifier.height(2.dp))
                Text(caption, style = BnType.caption.copy(color = c.muted))
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    if (note != null) {
        Text(
            note,
            Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(BnRadius.control))
                .background(if (failed) c.sunkenSoft else c.accentSoft).padding(12.dp),
            style = BnType.caption.copy(color = if (failed) c.danger else c.highlightText, lineHeight = BnType.caption.fontSize * 1.4f),
        )
    }
    val label = when {
        busy && step == ProBuyStep.ACTIVATING -> "Turning on Pro…"
        busy && step == ProBuyStep.BUYING -> "Opening Google Play…"
        busy -> "Signing in…"
        price == null -> "Get Pro"
        else -> "Get Pro · $price"
    }
    BuyButton(label, busy, if (busy || step == ProBuyStep.PENDING) null else onGetPro)
    Spacer(Modifier.height(10.dp))
    Text(
        if (email == null) "You'll sign in with Google so Pro works on all your devices."
        else "For $email. Works on every device you sign in on.",
        Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = BnType.caption.copy(color = c.muted),
    )
    Spacer(Modifier.height(10.dp))
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
        BnButton("Restore purchase", if (busy || email == null) null else onRestore, kind = BnButtonKind.Quiet, height = 36.dp)
        BnButton("Terms", { open(context, TERMS_URL) }, kind = BnButtonKind.Quiet, height = 36.dp)
        BnButton("Privacy", { open(context, PRIVACY_URL) }, kind = BnButtonKind.Quiet, height = 36.dp)
    }
}

@Composable
private fun BuyButton(label: String, busy: Boolean, onClick: (() -> Unit)?) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(BnRadius.control)
    Row(
        Modifier.fillMaxWidth().height(50.dp).clip(shape)
            .background(if (onClick == null && !busy) c.accent.copy(alpha = 0.4f) else c.accent)
            .clickable(enabled = onClick != null) { onClick?.invoke() },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
        }
        Text(label, style = BnType.bodyLarge.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
    }
}

/** A small lock on things that need Pro, for free users (nothing once Pro is on). */
@Composable
fun ProLockBadge(modifier: Modifier = Modifier, size: Dp = 14.dp) {
    val pro by Pro.isPro.collectAsState()
    if (pro) return
    val c = BnTheme.colors
    Box(modifier.clip(CircleShape).background(c.accentSoft).padding(size * 0.25f), contentAlignment = Alignment.Center) {
        Icon(Lucide.Lock, "BadNotes Pro", Modifier.size(size), tint = c.highlightText)
    }
}

/**
 * Settings › BadNotes Pro: for free users what Pro gives and Get Pro; for Pro users a thank you,
 * the Google account it belongs to, and Restore purchase.
 */
@Composable
fun ProSettings() {
    val c = BnTheme.colors
    val context = LocalContext.current
    val pro by Pro.isPro.collectAsState()
    val licence by Pro.licence.collectAsState()
    val email by CloudSync.email.collectAsState()
    val step by ProBilling.step.collectAsState()
    val message by ProBilling.message.collectAsState()
    var restoring by remember { mutableStateOf(false) }
    Spacer(Modifier.height(18.dp))
    BnCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BnLogo(40.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(if (pro) "You have BadNotes Pro" else "BadNotes Pro", style = BnType.section.copy(color = c.text))
                Spacer(Modifier.height(2.dp))
                Text(
                    if (pro) "Thank you! Tied to ${licence?.email ?: email ?: "this device"}."
                    else "Unlimited notebooks, every cover, note lock and more. Pay once.",
                    style = BnType.caption.copy(color = c.muted),
                )
            }
            Spacer(Modifier.width(12.dp))
            if (pro) BnButton("Restore", { restoring = true; ProBilling.restore(context) })
            else BnButton("Get Pro", { ProPaywall.show() }, kind = BnButtonKind.Primary)
        }
    }
    if (!pro) {
        Spacer(Modifier.height(14.dp))
        BnCard(Modifier.fillMaxWidth(), padding = PaddingValues(16.dp)) {
            for ((icon, title, caption) in Benefits) {
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, Modifier.size(16.dp), tint = c.accentStrong)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        Text(caption, style = BnType.caption.copy(color = c.muted))
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        BnButton(
            "Restore purchase", if (email == null) null else ({ restoring = true; ProBilling.restore(context) }),
            kind = BnButtonKind.Quiet, height = 36.dp,
        )
    }
    val line = when {
        !restoring -> null
        step == ProBuyStep.ACTIVATING -> "Checking your purchase…"
        step == ProBuyStep.DONE -> "BadNotes Pro is on."
        else -> message
    }
    if (line != null) Text(line, Modifier.padding(start = 4.dp, top = 8.dp).alpha(0.9f), style = BnType.caption.copy(color = if (step == ProBuyStep.FAILED) c.danger else c.muted))
    Text(
        if (email == null) "Pro belongs to a Google account: sign in under Account & Sync to buy it or bring it back."
        else "Pro belongs to $email and works on every device you sign in on with it. Signing out turns it off on this device.",
        Modifier.padding(start = 4.dp, top = 10.dp), style = BnType.caption.copy(color = c.muted),
    )
}

/** The covers of the free version: the first [com.badnotes.ink.pro.ProLimits.FREE_COVERS] plain colours. */
object ProCovers {
    private val free: Set<String> by lazy {
        com.badnotes.ink.ui.home.Covers.solidColors.take(com.badnotes.ink.pro.ProLimits.FREE_COVERS)
            .map { com.badnotes.ink.ui.home.Covers.solid(it).id }.toSet()
    }

    /** No cover, or a free one. */
    fun isFree(id: String?): Boolean = id.isNullOrEmpty() || id in free

    /** True if cover [id] may be chosen now ([current], what the notebook has already, always may); else the paywall. */
    fun mayChoose(id: String?, current: String? = null): Boolean =
        isFree(id) || id == current || Pro.require(ProFeature.COVERS)
}
