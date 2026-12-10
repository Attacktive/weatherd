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
import com.android.billingclient.api.PurchasesResult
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
	private var checkoutRecoveries: MutableMap<String, CoffeeRecoveryReceipt>? = null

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
					finishCheckout()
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
			finishCheckout()
			refresh()
			onFailure()
		}
	}

	fun close() = client.endConnection()

	private fun finishCheckout() {
		checkoutOpen = false
		checkoutRecoveries = null
	}

	private fun releaseRecoveredCheckout(purchases: List<Purchase>?) {
		val recoveries = checkoutRecoveries ?: return
		if (recoveries.any { (token, receipt) -> receipt.consumed || receipt.confirmedOwned && purchases?.none { it.purchaseToken == token } == true }) {
			finishCheckout()
		}
	}

	private suspend fun rememberUnsettledCheckout(purchase: Purchase, priorInventory: List<Purchase>?) {
		if (!checkoutOpen) {
			return
		}

		val recoveries = checkoutRecoveries ?: mutableMapOf<String, CoffeeRecoveryReceipt>().also { checkoutRecoveries = it }
		val token = purchase.purchaseToken
		val receipt = recoveries.getOrPut(token) { CoffeeRecoveryReceipt.track(purchase.coffeeRecoveryKey()) }
		val currentInventory = client.queryCoffeeInventory().ownedPurchases()
		if (currentInventory != null) {
			receipt.confirmedOwned = currentInventory.ownsPaidCoffee(token)
		} else if (priorInventory?.ownsPaidCoffee(token) == true) {
			receipt.confirmedOwned = true
		}
	}

	private fun List<Purchase>.ownsPaidCoffee(token: String) = any { it.isPaidCoffee() && it.purchaseToken == token }

	private suspend fun reconcilePurchases(reported: List<Purchase>): Boolean {
		val initialInventory = queryAndQueueRecovery(reported)
		val callbackSettlement = settlePurchases(reported, initialInventory.ownedPurchases(), Purchase::isPaidCoffee)
		val purchases = refreshInventory(initialInventory, reported, callbackSettlement.checkOwnership).ownedPurchases()
		val callbacksSettled = purchases != null && callbackSettlement.confirmedBy { purchases.none { it.hasPaidCallback(reported) } }
		val unconfirmedCallbacks = settleUnconfirmedCallbacks(reported, purchases)
		val inventorySettlement = settlePurchases(purchases.orEmpty(), purchases) { it.isCoffee() && !it.hasPaidCallback(reported) }

		return callbacksSettled && !unconfirmedCallbacks && inventorySettlement.confirmedBy {
			queryAndQueueRecovery(reported).ownedPurchases()?.none(Purchase::isCoffee) == true
		}
	}

	private suspend fun refreshInventory(initial: PurchasesResult, reported: List<Purchase>, checkOwnership: Boolean): PurchasesResult {
		val retryInventory = initial.billingResult.responseCode.isRetryableCoffeeError()
		if (retryInventory) {
			delay(1.seconds)
		}

		return if (retryInventory || checkOwnership) {
			queryAndQueueRecovery(reported)
		} else {
			initial
		}
	}

	private suspend fun settleUnconfirmedCallbacks(reported: List<Purchase>, purchases: List<Purchase>?): Boolean {
		var unconfirmed = false
		for (purchase in reported) {
			if (purchase.isCoffee() && !purchase.isPaidCoffee() && purchases?.none { it.purchaseToken == purchase.purchaseToken } != false) {
				settlePurchase(purchase)
				unconfirmed = true
			}
		}

		return unconfirmed
	}

	private suspend inline fun settlePurchases(purchases: List<Purchase>, inventory: List<Purchase>?, include: (Purchase) -> Boolean): Settlement {
		var settlement = Settlement.SETTLED
		for (purchase in purchases) {
			if (include(purchase)) {
				settlement = settlement.combine(settlePurchase(purchase, inventory))
			}
		}

		return settlement
	}

	private suspend fun queryAndQueueRecovery(reported: List<Purchase>) = client.queryCoffeeInventory().also { inventory ->
		val purchases = inventory.ownedPurchases()
		releaseRecoveredCheckout(purchases)
		for (purchase in purchases.orEmpty()) {
			if (purchase.isPaidCoffee() && !purchase.hasPaidCallback(reported)) {
				queueRecovery(purchase.coffeeRecoveryKey())
			}
		}
	}

	private fun Purchase.hasPaidCallback(reported: List<Purchase>) = reported.any { it.isPaidCoffee() && it.purchaseToken == purchaseToken }

	private suspend fun settlePurchase(purchase: Purchase, priorInventory: List<Purchase>? = null): Settlement {
		if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) {
			if (purchase.purchaseState == Purchase.PurchaseState.PENDING) {
				finishCheckout()
			}

			return Settlement.UNSETTLED
		}

		val params = ConsumeParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
		var attempt = 1
		var retryDelay = 1.seconds
		while (true) {
			val response = client.consumePurchase(params).billingResult.responseCode
			if (response == OK) {
				finishCheckout()

				return Settlement.SETTLED
			}

			// A duplicate callback must not release a newer checkout's lock.
			if (response == ITEM_NOT_OWNED) {
				return Settlement.CHECK_OWNERSHIP
			}

			if (!response.isRetryableCoffeeError() || attempt == CONSUME_ATTEMPTS) {
				rememberUnsettledCheckout(purchase, priorInventory)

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

	private enum class Settlement(val unsettled: Boolean, val checkOwnership: Boolean) {
		SETTLED(false, false),
		CHECK_OWNERSHIP(false, true),
		UNSETTLED(true, false),
		UNSETTLED_CHECK_OWNERSHIP(true, true);

		fun combine(other: Settlement): Settlement {
			val anyUnsettled = unsettled || other.unsettled
			val anyCheckOwnership = checkOwnership || other.checkOwnership

			return when {
				anyUnsettled && anyCheckOwnership -> UNSETTLED_CHECK_OWNERSHIP
				anyUnsettled -> UNSETTLED
				anyCheckOwnership -> CHECK_OWNERSHIP
				else -> SETTLED
			}
		}

		inline fun confirmedBy(check: () -> Boolean) = !unsettled && (!checkOwnership || check())
	}
}

private const val CONSUME_ATTEMPTS = 3

private val COFFEE_PRODUCT_QUERY = QueryProductDetailsParams.newBuilder()
	.setProductList(listOf(QueryProductDetailsParams.Product.newBuilder().setProductId(COFFEE_PRODUCT_ID).setProductType(BillingClient.ProductType.INAPP).build()))
	.build()
