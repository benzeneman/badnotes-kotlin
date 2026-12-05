package com.badnotes.ink.pro

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/** Where buying Pro is up to. */
enum class ProBuyStep {
    /** Nothing going on. */
    IDLE,
    /** Google Play's sheet is up. */
    BUYING,
    /** Paid (or restoring); the licence server is checking the purchase. */
    ACTIVATING,
    /** Paid with something that takes a while (UPI, cash): Pro turns on when Google says it went through. */
    PENDING,
    /** Paid, but the server couldn't be reached: the purchase is kept and sent again. */
    WAITING,
    /** Pro is on. */
    DONE,
    /** It didn't work; see [ProBilling.message]. */
    FAILED,
}

/**
 * Buying Pro with Google Play Billing: the one-time product [PRODUCT_ID], tied to the signed-in
 * Google account on the licence server. A purchase is acknowledged to Play only after the server
 * recorded it (Play refunds unacknowledged purchases after 3 days); until then its token is kept
 * on disk ([Pro.waiting]) and sent again on start, on return to the app and on Restore.
 */
object ProBilling {
    const val PRODUCT_ID = "pro_lifetime"

    private val _product = MutableStateFlow<ProductDetails?>(null)

    /** Play's price in the user's currency ("₹599.00"); null until loaded or where Play isn't there. */
    private val _price = MutableStateFlow<String?>(null)
    val price: StateFlow<String?> = _price

    private val _step = MutableStateFlow(ProBuyStep.IDLE)
    val step: StateFlow<ProBuyStep> = _step

    /** What to tell the user about [step], when there's something to say. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val activating = Mutex()
    private var app: Context? = null
    private var client: BillingClient? = null

    private const val PENDING_TEXT = "Your payment is processing. Pro turns on by itself when it goes through."
    private const val WAITING_TEXT = "Payment received. We'll finish turning on Pro when you're online."

    /** The id Google Play keeps with the purchase, so the server can check whose it is: SHA-256 of the email, hex. */
    fun accountId(email: String): String =
        MessageDigest.getInstance("SHA-256").digest(email.trim().lowercase().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun set(to: ProBuyStep, text: String? = null) {
        _step.value = to
        _message.value = text
    }

    /** The paywall opens: a finished or failed attempt is forgotten (a pending or waiting one stays). */
    fun resetForPaywall() {
        if (_step.value != ProBuyStep.PENDING && _step.value != ProBuyStep.WAITING && _step.value != ProBuyStep.ACTIVATING) set(ProBuyStep.IDLE)
    }

    private val listener = PurchasesUpdatedListener { result, purchases ->
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> purchases.orEmpty().forEach { onPurchase(it, fromRestore = false) }
            BillingClient.BillingResponseCode.USER_CANCELED -> set(ProBuyStep.IDLE)
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> app?.let { restore(it) }
            else -> set(ProBuyStep.FAILED, playMessage(result))
        }
    }

    /** Sets up Play Billing, loads the price and finishes any purchase left half done. Safe to call again. */
    fun init(c: Context) {
        val a = c.applicationContext
        if (app == null) app = a
        if (client == null) {
            client = runCatching {
                BillingClient.newBuilder(a)
                    .setListener(listener)
                    .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                    .enableAutoServiceReconnection()
                    .build()
            }.getOrNull()
        }
        scope.launch {
            loadProduct()
            // paid but never acknowledged (the app closed before the server answered): finish it
            for (p in owned()) if (p.purchaseState == Purchase.PurchaseState.PURCHASED && !p.isAcknowledged) activate(a, p)
            retryWaiting(a)
        }
    }

    /** Connected to Play, or null where Play Billing isn't available. */
    private suspend fun ready(): BillingClient? {
        val c = client ?: return null
        if (c.isReady) return c
        val ok = withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine<Boolean> { cont ->
                val once = AtomicBoolean(false)
                runCatching {
                    c.startConnection(object : BillingClientStateListener {
                        override fun onBillingSetupFinished(result: BillingResult) {
                            if (once.compareAndSet(false, true)) cont.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                        }

                        override fun onBillingServiceDisconnected() {
                            if (once.compareAndSet(false, true)) cont.resume(false)
                        }
                    })
                }.onFailure { if (once.compareAndSet(false, true)) cont.resume(false) }
            }
        } ?: false
        return if (ok && c.isReady) c else null
    }

    /** Fetches the product (and its price) from Google Play if it isn't loaded yet. */
    suspend fun loadProduct() {
        if (_product.value != null) return
        val c = ready() ?: return
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            listOf(
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(PRODUCT_ID).setProductType(BillingClient.ProductType.INAPP).build(),
            ),
        ).build()
        val details = suspendCancellableCoroutine<ProductDetails?> { cont ->
            c.queryProductDetailsAsync(params) { result, list ->
                cont.resume(if (result.responseCode == BillingClient.BillingResponseCode.OK) list.productDetailsList.firstOrNull { it.productId == PRODUCT_ID } else null)
            }
        }
        if (details != null) {
            _product.value = details
            _price.value = details.oneTimePurchaseOfferDetails?.formattedPrice
        }
    }

    /** What Play says this account owns (one-time products), or empty. */
    private suspend fun owned(): List<Purchase> {
        val c = ready() ?: return emptyList()
        val params = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
        return suspendCancellableCoroutine<List<Purchase>> { cont ->
            c.queryPurchasesAsync(params) { result, list ->
                cont.resume(if (result.responseCode == BillingClient.BillingResponseCode.OK) list.filter { PRODUCT_ID in it.products } else emptyList())
            }
        }
    }

    /** Opens Google Play's purchase sheet over [activity]. The signed-in Google account must be there ([Pro.account]). */
    fun buy(activity: Activity) {
        val email = Pro.account ?: return set(ProBuyStep.FAILED, "Sign in with Google first.")
        scope.launch {
            set(ProBuyStep.BUYING)
            loadProduct()
            val c = ready()
            val details = _product.value
            if (c == null || details == null) {
                set(ProBuyStep.FAILED, "Google Play isn't ready on this device. Check that you're signed in to the Play Store and try again.")
                return@launch
            }
            val product = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details)
            details.oneTimePurchaseOfferDetails?.offerToken?.takeIf { it.isNotEmpty() }?.let { product.setOfferToken(it) }
            val params = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(product.build()))
                .setObfuscatedAccountId(accountId(email))
                .build()
            val result = runCatching { c.launchBillingFlow(activity, params) }.getOrNull()
                ?: return@launch set(ProBuyStep.FAILED, "Couldn't open Google Play. Try again.")
            when (result.responseCode) {
                BillingClient.BillingResponseCode.OK -> Unit // the answer comes to [listener]
                BillingClient.BillingResponseCode.USER_CANCELED -> set(ProBuyStep.IDLE)
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> restore(activity)
                else -> set(ProBuyStep.FAILED, playMessage(result))
            }
        }
    }

    /** Restore purchase: what Play has for this account goes to the server; else the server is asked directly. */
    fun restore(c: Context) {
        val a = c.applicationContext
        scope.launch {
            set(ProBuyStep.ACTIVATING)
            val bought = owned().filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
            for (p in bought) activate(a, p)
            if (bought.isNotEmpty() && _step.value != ProBuyStep.ACTIVATING) return@launch
            val reply = Pro.refresh(a, force = true)
            when {
                Pro.has -> set(ProBuyStep.DONE)
                owned().any { it.purchaseState == Purchase.PurchaseState.PENDING } -> set(ProBuyStep.PENDING, PENDING_TEXT)
                Pro.account == null || reply == null -> set(ProBuyStep.FAILED, "Sign in with the Google account you bought Pro with.")
                reply is LicenceReply.Refused -> set(ProBuyStep.FAILED, reply.message)
                else -> set(ProBuyStep.FAILED, "No purchase found for this Google account.")
            }
        }
    }

    private fun onPurchase(p: Purchase, fromRestore: Boolean) {
        if (PRODUCT_ID !in p.products) return
        val a = app ?: return
        when (p.purchaseState) {
            Purchase.PurchaseState.PENDING -> set(ProBuyStep.PENDING, PENDING_TEXT)
            Purchase.PurchaseState.PURCHASED -> scope.launch { activate(a, p) }
            else -> if (!fromRestore) set(ProBuyStep.IDLE)
        }
    }

    /** Sends a paid purchase to the server; acknowledges it to Play once the server has it. */
    private suspend fun activate(c: Context, p: Purchase): Unit = activating.withLock {
        // kept until the server has it, so a paid purchase is never lost
        Pro.setWaiting(c, p.purchaseToken, p.orderId)
        set(ProBuyStep.ACTIVATING)
        val refused = Pro.verifyPlay(c, PRODUCT_ID, p.purchaseToken, p.orderId)
        when {
            refused == null -> {
                Pro.setWaiting(c, null, null)
                if (!p.isAcknowledged) acknowledge(p.purchaseToken)
                set(ProBuyStep.DONE)
            }
            refused.code == "pending" -> set(ProBuyStep.PENDING, PENDING_TEXT)
            refused.retryLater -> set(ProBuyStep.WAITING, WAITING_TEXT)
            // signed out meanwhile: kept, sent once they sign in again
            refused.code == "unauthorized" -> set(ProBuyStep.WAITING, refused.message)
            else -> {
                // refunded, another account's, not a real purchase: nothing to keep
                Pro.setWaiting(c, null, null)
                set(ProBuyStep.FAILED, refused.message)
            }
        }
    }

    private suspend fun acknowledge(token: String) {
        val c = ready() ?: return
        val params = AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build()
        suspendCancellableCoroutine<Unit> { cont -> c.acknowledgePurchase(params) { cont.resume(Unit) } }
    }

    /** Sends a purchase that was paid but not yet recorded by the server (start, return to the app, sign-in). */
    suspend fun retryWaiting(c: Context) {
        val (token, order) = Pro.waiting(c) ?: return
        if (Pro.account == null) return
        activating.withLock {
            if (Pro.waiting(c)?.first != token) return@withLock
            val refused = Pro.verifyPlay(c, PRODUCT_ID, token, order)
            when {
                refused == null -> {
                    Pro.setWaiting(c, null, null)
                    if (_step.value == ProBuyStep.WAITING || _step.value == ProBuyStep.PENDING) set(ProBuyStep.DONE)
                }
                refused.retryLater || refused.code == "unauthorized" -> Unit
                else -> Pro.setWaiting(c, null, null)
            }
        }
        // the server has it now: acknowledge it to Play
        if (Pro.waiting(c) == null) for (p in owned()) if (p.purchaseState == Purchase.PurchaseState.PURCHASED && !p.isAcknowledged) acknowledge(p.purchaseToken)
    }

    private fun playMessage(r: BillingResult): String = when (r.responseCode) {
        BillingClient.BillingResponseCode.BILLING_UNAVAILABLE, BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE ->
            "Google Play isn't available. Check that you're signed in to the Play Store and online."
        BillingClient.BillingResponseCode.NETWORK_ERROR -> "No internet connection. Try again."
        BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> "BadNotes Pro isn't available to buy right now."
        else -> "The purchase didn't go through. Try again."
    }
}
