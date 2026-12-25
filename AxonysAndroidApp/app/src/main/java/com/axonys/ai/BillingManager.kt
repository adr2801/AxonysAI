package com.axonys.ai

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.CompletableDeferred

object BillingRuntime {
    var manager: BillingManager? = null
}

enum class AxonysProduct(val productId: String, val creditsPercent: Double? = null) {
    CREDITS_SMALL("axonys_credits_small", 100.0),
    CREDITS_MEDIUM("axonys_credits_medium", 300.0),
    CREDITS_LARGE("axonys_credits_large", 750.0),
    PLUS_MONTHLY("axonys_plus_monthly")
}

class BillingManager(
    context: Context,
    private val onProductsUpdated: (List<ProductDetails>) -> Unit = {},
    private val onPurchaseToken: (productIds: List<String>, token: String, silent: Boolean) -> Unit = { _, _, _ -> },
    private val onError: (String) -> Unit = {}
) : BillingClientStateListener {
    private val productsById = mutableMapOf<String, ProductDetails>()

    /** Horodatage du dernier rejeu, pour ne pas interroger Play à chaque reprise. */
    private var lastRestoreElapsed = 0L

    private val client = BillingClient.newBuilder(context.applicationContext)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder().enableOneTimeProducts().build()
        )
        .enableAutoServiceReconnection()
        .setListener(PurchasesUpdatedListener { result, purchases -> handlePurchases(result, purchases) })
        .build()

    fun connect() {
        if (!client.isReady) client.startConnection(this)
        else {
            queryProducts()
            restore()
        }
    }

    override fun onBillingSetupFinished(result: BillingResult) {
        if (result.responseCode == BillingClient.BillingResponseCode.OK) {
            queryProducts()
            // Un achat payé mais non consommé (app tuée, réseau coupé, validation
            // serveur en échec) doit être rejoué dès que la connexion Play est
            // prête. Sinon Play le considère toujours possédé et refuse le rachat
            // (ITEM_ALREADY_OWNED / « Vous possédez déjà cet article »).
            restore()
        } else {
            onError("Google Play Billing indisponible (${result.responseCode})")
        }
    }

    override fun onBillingServiceDisconnected() = Unit

    private fun queryProducts() {
        val inAppProducts = AxonysProduct.entries
            .filter { it != AxonysProduct.PLUS_MONTHLY }
            .map {
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(it.productId)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
            }
        val subProducts = AxonysProduct.entries
            .filter { it == AxonysProduct.PLUS_MONTHLY }
            .map {
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(it.productId)
                    .setProductType(BillingClient.ProductType.SUBS)
                    .build()
            }

        if (inAppProducts.isNotEmpty()) {
            client.queryProductDetailsAsync(
                QueryProductDetailsParams.newBuilder().setProductList(inAppProducts).build()
            ) { result, details ->
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    synchronized(productsById) {
                        details.productDetailsList.forEach { productsById[it.productId] = it }
                    }
                    onProductsUpdated(synchronized(productsById) { productsById.values.toList() })
                } else {
                    onError("Catalogue Play In-App indisponible (${result.responseCode})")
                }
            }
        }

        if (subProducts.isNotEmpty()) {
            client.queryProductDetailsAsync(
                QueryProductDetailsParams.newBuilder().setProductList(subProducts).build()
            ) { result, details ->
                if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                    synchronized(productsById) {
                        details.productDetailsList.forEach { productsById[it.productId] = it }
                    }
                    onProductsUpdated(synchronized(productsById) { productsById.values.toList() })
                } else {
                    onError("Catalogue Play Abonnements indisponible (${result.responseCode})")
                }
            }
        }
    }

    fun launchProduct(activity: Activity, productId: String) {
        productsById[productId]?.let { launch(activity, it) }
            ?: onError("Produit Play non chargé: $productId")
    }

    /** Prix localisé Play du produit (null tant que le catalogue n'est pas
     *  chargé ou si Play ne fournit aucun prix) : l'écran d'achat ne doit
     *  jamais proposer un achat sans prix affiché (audit v9). */
    fun formattedPrice(productId: String): String? = synchronized(productsById) {
        val product = productsById[productId] ?: return null
        product.oneTimePurchaseOfferDetailsList?.firstOrNull()?.formattedPrice
            ?: product.subscriptionOfferDetails?.firstOrNull()
                ?.pricingPhases?.pricingPhaseList?.firstOrNull()?.formattedPrice
    }

    /** Prix connus par produit, pour l'écran d'achat. */
    fun productPrices(): Map<String, String> =
        AxonysProduct.entries.mapNotNull { product ->
            formattedPrice(product.productId)?.let { product.productId to it }
        }.toMap()

    fun launch(activity: Activity, product: ProductDetails) {
        val offer = product.subscriptionOfferDetails?.firstOrNull()?.offerToken
        val params = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(product)
            .apply { if (offer != null) setOfferToken(offer) }
            .build()
        val result = client.launchBillingFlow(
            activity,
            BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(params)).build()
        )
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> Unit
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                // Play garde l'article possédé tant qu'il n'est pas consommé :
                // rejoue la validation pour libérer le pack au lieu d'échouer.
                onError("Achat déjà possédé côté Google Play — rejeu de la validation")
                restore(force = true)
            }
            else -> onError("Achat impossible (${result.responseCode})")
        }
    }

    fun restore(force: Boolean = false) {
        if (!client.isReady) return
        val now = SystemClock.elapsedRealtime()
        if (!force && lastRestoreElapsed != 0L &&
            now - lastRestoreElapsed < RESTORE_MIN_INTERVAL_MS
        ) return
        lastRestoreElapsed = now
        queryPurchases(BillingClient.ProductType.INAPP)
        queryPurchases(BillingClient.ProductType.SUBS)
    }

    private fun queryPurchases(productType: String) {
        client.queryPurchasesAsync(
            QueryPurchasesParams.newBuilder().setProductType(productType).build()
        ) { result, purchases ->
            if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                purchases.forEach { handlePurchase(it, silent = true) }
            }
        }
    }

    private fun handlePurchases(result: BillingResult, purchases: List<Purchase>?) {
        if (result.responseCode != BillingClient.BillingResponseCode.OK) {
            if (result.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) onError("Achat échoué (${result.responseCode})")
            return
        }
        purchases.orEmpty().forEach { handlePurchase(it, silent = false) }
    }

    private fun handlePurchase(purchase: Purchase, silent: Boolean) {
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) return
        onPurchaseToken(purchase.products, purchase.purchaseToken, silent)
        // Les crédits sont des consommables : c'est consumeAsync qui les acquitte,
        // après validation serveur. Acquitter ici les rendrait définitivement
        // possédés même si la validation échoue (débit sans crédit, rachat bloqué,
        // plus de remboursement automatique). Les abonnements restent acquittés
        // dès réception.
        val isSubscription = purchase.products.any { it == AxonysProduct.PLUS_MONTHLY.productId }
        if (isSubscription && !purchase.isAcknowledged) {
            client.acknowledgePurchase(
                com.android.billingclient.api.AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken).build()
            ) { result ->
                if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                    onError("Achat reçu mais non confirmé (${result.responseCode})")
                }
            }
        }
    }

    /// Consomme un achat in-app (crédits) côté Google Play après validation serveur,
    /// afin que le pack puisse être racheté plusieurs fois.
    /// Les abonnements (Plus) ne sont pas consommés.
    /// Attend le résultat de la consommation avant de retourner.
    suspend fun consumePurchaseSuspend(purchaseToken: String): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        client.consumeAsync(
            com.android.billingclient.api.ConsumeParams.newBuilder()
                .setPurchaseToken(purchaseToken)
                .build()
        ) { result, _ ->
            deferred.complete(result.responseCode == BillingClient.BillingResponseCode.OK)
        }
        return deferred.await()
    }

    /// Acquitte un achat déjà validé par le serveur quand la consommation a
    /// échoué, pour éviter le remboursement automatique au bout de trois jours.
    /// La consommation reste à retenter (rejeu `restore`) pour libérer le pack.
    suspend fun acknowledgePurchaseSuspend(purchaseToken: String): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        client.acknowledgePurchase(
            com.android.billingclient.api.AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchaseToken)
                .build()
        ) { result ->
            deferred.complete(result.responseCode == BillingClient.BillingResponseCode.OK)
        }
        return deferred.await()
    }

    private companion object {
        /** Évite d'interroger Google Play à chaque reprise de l'activité. */
        const val RESTORE_MIN_INTERVAL_MS = 30_000L
    }
}

