package xyz.attacktive.weatherd.ui.home

import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode.ITEM_NOT_OWNED
import com.android.billingclient.api.BillingClient.BillingResponseCode.NETWORK_ERROR
import com.android.billingclient.api.BillingClient.BillingResponseCode.OK
import com.android.billingclient.api.BillingClient.BillingResponseCode.SERVICE_DISCONNECTED
import com.android.billingclient.api.BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.consumePurchase
import com.android.billingclient.api.queryProductDetails

internal sealed interface CoffeeCheckoutState {
	data object Unavailable : CoffeeCheckoutState
	data object Busy : CoffeeCheckoutState
	data class Available(val details: ProductDetails, val offerToken: String) : CoffeeCheckoutState
}

internal class CoffeeCheckout(private val scope: CoroutineScope, createClient: (PurchasesUpdatedListener) -> BillingClient) {
	private val checkoutState = MutableStateFlow<CoffeeCheckoutState>(CoffeeCheckoutState.Unavailable)
	private val reconciliation = Mutex()
	private var checkoutOpen = false

	private val client = createClient(PurchasesUpdatedListener(::onPurchasesUpdated))

	val state = checkoutState.asStateFlow()

	fun refresh() = reconcile()

	private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
		val reported = if (result.responseCode == OK) purchases.orEmpty() else emptyList()
		reconcile(reported = reported, checkoutFinished = reported.isEmpty())
	}

	private fun reconcile(reported: List<Purchase> = emptyList(), checkoutFinished: Boolean = false) {
		scope.launch {
			reconciliation.withLock {
				if (checkoutFinished) {
					checkoutOpen = false
				}

				if (checkoutState.value != CoffeeCheckoutState.Unavailable) {
					checkoutState.value = CoffeeCheckoutState.Busy
				}

				checkoutState.value = if (connect()) {
					val canBuy = reconcilePurchases(reported)
					val offer = queryCoffee()

					when {
						offer == null -> CoffeeCheckoutState.Unavailable
						!checkoutOpen && canBuy -> offer
						else -> CoffeeCheckoutState.Busy
					}
				} else {
					CoffeeCheckoutState.Unavailable
				}
			}
		}
	}

	fun launch(onFailure: () -> Unit, open: (BillingClient, CoffeeCheckoutState.Available) -> BillingResult) {
		val offer = checkoutState.value as? CoffeeCheckoutState.Available ?: return
		checkoutOpen = true
		checkoutState.value = CoffeeCheckoutState.Busy

		if (open(client, offer).responseCode != OK) {
			checkoutOpen = false
			refresh()
			onFailure()
		}
	}

	fun close() = client.endConnection()

	private suspend fun connect(): Boolean {
		if (client.isReady) {
			return true
		}

		val connected = CompletableDeferred<Boolean>()
		client.startConnection(object : BillingClientStateListener {
			override fun onBillingSetupFinished(result: BillingResult) {
				connected.complete(result.responseCode == OK)
			}

			override fun onBillingServiceDisconnected() = Unit
		})

		return connected.await()
	}

	private suspend fun queryPurchases() = suspendCancellableCoroutine<List<Purchase>?> { continuation ->
		client.queryPurchasesAsync(COFFEE_PURCHASES_QUERY) { result, orders ->
			continuation.resume(if (result.responseCode == OK) orders else null)
		}
	}

	private suspend fun reconcilePurchases(reported: List<Purchase>): Boolean {
		val purchases = queryPurchases()

		var canBuy = settleReportedPurchases(reported, purchases) && purchases != null
		for (purchase in purchases.orEmpty()) {
			if (COFFEE_PRODUCT_ID !in purchase.products || purchase.hasCompletedCallback(reported)) {
				continue
			}

			canBuy = settlePurchase(purchase) && canBuy
		}

		return canBuy
	}

	private suspend fun settleReportedPurchases(reported: List<Purchase>, purchases: List<Purchase>?): Boolean {
		var settled = true
		for (purchase in reported) {
			if (COFFEE_PRODUCT_ID !in purchase.products || purchase.isSupersededByInventory(purchases)) {
				continue
			}

			settled = settlePurchase(purchase) && settled
		}

		return settled
	}

	// An owned order can have moved from pending to purchased since the callback.
	private fun Purchase.isSupersededByInventory(purchases: List<Purchase>?) = purchaseState != Purchase.PurchaseState.PURCHASED && purchases?.any { it.purchaseToken == purchaseToken } == true

	private fun Purchase.hasCompletedCallback(reported: List<Purchase>) = reported.any { it.purchaseState == Purchase.PurchaseState.PURCHASED && it.purchaseToken == purchaseToken }

	private suspend fun settlePurchase(purchase: Purchase): Boolean {
		if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
			if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
				checkoutOpen = false
			}

			return false
		}

		val params = ConsumeParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
		var attempt = 1
		var retryDelay = 1.seconds
		while (true) {
			val response = client.consumePurchase(params).billingResult.responseCode
			when (response) {
				OK -> {
					checkoutOpen = false

					return true
				}

				// A duplicate callback must not release a newer checkout's lock.
				ITEM_NOT_OWNED -> return queryPurchases()?.none { COFFEE_PRODUCT_ID in it.products } == true
				NETWORK_ERROR, SERVICE_DISCONNECTED, SERVICE_UNAVAILABLE -> {
					if (attempt == CONSUME_ATTEMPTS) {
						return false
					}
				}

				else -> return false
			}

			delay(retryDelay)
			attempt++
			retryDelay *= 2
		}
	}

	private suspend fun queryCoffee(): CoffeeCheckoutState.Available? {
		val result = client.queryProductDetails(COFFEE_PRODUCT_QUERY)
		if (result.billingResult.responseCode != OK) {
			return null
		}

		val details = result.productDetailsList?.find { it.productId == COFFEE_PRODUCT_ID } ?: return null
		val offerToken = details.oneTimePurchaseOfferDetails?.offerToken ?: return null

		return CoffeeCheckoutState.Available(details, offerToken)
	}
}

private const val COFFEE_PRODUCT_ID = "buy_me_a_coffee"
private const val CONSUME_ATTEMPTS = 3

private val COFFEE_PRODUCT_QUERY = QueryProductDetailsParams.newBuilder()
	.setProductList(listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(COFFEE_PRODUCT_ID).setProductType(BillingClient.ProductType.INAPP).build()))
	.build()

private val COFFEE_PURCHASES_QUERY = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
