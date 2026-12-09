package xyz.attacktive.weatherd.ui.home

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode.ITEM_NOT_OWNED
import com.android.billingclient.api.BillingClient.BillingResponseCode.OK
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.consumePurchase
import com.android.billingclient.api.queryProductDetails

internal sealed interface CoffeeCheckoutState {
	data object Unavailable : CoffeeCheckoutState
	data object Busy : CoffeeCheckoutState
	data class Available(val details: ProductDetails, val offerToken: String) : CoffeeCheckoutState
}

internal class CoffeeCheckout(
	private val scope: CoroutineScope,
	private val queueRecovery: (String) -> Unit,
	createClient: (PurchasesUpdatedListener) -> BillingClient
) {
	private val checkoutState = MutableStateFlow<CoffeeCheckoutState>(CoffeeCheckoutState.Unavailable)
	private var checkoutOpen = false

	private val client = createClient(PurchasesUpdatedListener(::onPurchasesUpdated))

	val state = checkoutState.asStateFlow()

	fun refresh() = reconcile()

	private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) {
		val reported = if (result.responseCode == OK) purchases.orEmpty() else emptyList()
		reported.queuePaidCoffeeRecovery(queueRecovery)
		reconcile(reported = reported, checkoutFinished = reported.isEmpty())
	}

	private fun reconcile(reported: List<Purchase> = emptyList(), checkoutFinished: Boolean = false) {
		scope.launch {
			coffeeReconciliation.withLock {
				if (checkoutFinished) {
					checkoutOpen = false
				}

				if (checkoutState.value != CoffeeCheckoutState.Unavailable) {
					checkoutState.value = CoffeeCheckoutState.Busy
				}

				checkoutState.value = if (client.connectForCoffee() == OK) {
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

	private suspend fun reconcilePurchases(reported: List<Purchase>): Boolean {
		var inventory = queryAndQueueRecovery(reported)
		var canBuy = true
		var checkOwnership = false
		for (purchase in reported) {
			if (purchase.isPaidCoffee()) {
				when (settlePurchase(purchase)) {
					Settlement.SETTLED -> Unit
					Settlement.CHECK_OWNERSHIP -> checkOwnership = true
					Settlement.UNSETTLED -> canBuy = false
				}
			}
		}

		val retryInventory = inventory.billingResult.responseCode.isRetryableCoffeeError()
		if (retryInventory || checkOwnership) {
			if (retryInventory) {
				delay(1.seconds)
			}

			inventory = queryAndQueueRecovery(reported)
		}

		val purchases = inventory.ownedPurchases()
		canBuy = canBuy && purchases != null && (!checkOwnership || purchases.none { it.hasPaidCallback(reported) })
		for (purchase in reported) {
			if (purchase.isCoffee() && !purchase.isPaidCoffee() && purchases?.none { it.purchaseToken == purchase.purchaseToken } != false) {
				settlePurchase(purchase)
				canBuy = false
			}
		}

		checkOwnership = false
		for (purchase in purchases.orEmpty()) {
			if (purchase.isCoffee() && !purchase.hasPaidCallback(reported)) {
				when (settlePurchase(purchase)) {
					Settlement.SETTLED -> Unit
					Settlement.CHECK_OWNERSHIP -> checkOwnership = true
					Settlement.UNSETTLED -> canBuy = false
				}
			}
		}

		return canBuy && (!checkOwnership || queryAndQueueRecovery(reported).ownedPurchases()?.none(Purchase::isCoffee) == true)
	}

	private suspend fun queryAndQueueRecovery(reported: List<Purchase>) = client.queryCoffeeInventory().also { inventory ->
		for (purchase in inventory.ownedPurchases().orEmpty()) {
			if (purchase.isPaidCoffee() && !purchase.hasPaidCallback(reported)) {
				queueRecovery(purchase.coffeeRecoveryKey())
			}
		}
	}

	private fun Purchase.hasPaidCallback(reported: List<Purchase>) = reported.any { it.isPaidCoffee() && it.purchaseToken == purchaseToken }

	private suspend fun settlePurchase(purchase: Purchase): Settlement {
		if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
			if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
				checkoutOpen = false
			}

			return Settlement.UNSETTLED
		}

		val params = ConsumeParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
		var attempt = 1
		var retryDelay = 1.seconds
		while (true) {
			val response = client.consumePurchase(params).billingResult.responseCode
			if (response == OK) {
				checkoutOpen = false

				return Settlement.SETTLED
			}

			// A duplicate callback must not release a newer checkout's lock.
			if (response == ITEM_NOT_OWNED) {
				return Settlement.CHECK_OWNERSHIP
			}

			if (!response.isRetryableCoffeeError() || attempt == CONSUME_ATTEMPTS) {
				return Settlement.UNSETTLED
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

	private enum class Settlement {
		SETTLED,
		CHECK_OWNERSHIP,
		UNSETTLED
	}
}

private const val CONSUME_ATTEMPTS = 3

private val COFFEE_PRODUCT_QUERY = QueryProductDetailsParams.newBuilder()
	.setProductList(listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(COFFEE_PRODUCT_ID).setProductType(BillingClient.ProductType.INAPP).build()))
	.build()
