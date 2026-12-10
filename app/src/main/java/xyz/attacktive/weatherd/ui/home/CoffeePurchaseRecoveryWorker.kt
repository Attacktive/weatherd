package xyz.attacktive.weatherd.ui.home

import java.security.MessageDigest
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode.ERROR
import com.android.billingclient.api.BillingClient.BillingResponseCode.ITEM_NOT_OWNED
import com.android.billingclient.api.BillingClient.BillingResponseCode.NETWORK_ERROR
import com.android.billingclient.api.BillingClient.BillingResponseCode.OK
import com.android.billingclient.api.BillingClient.BillingResponseCode.SERVICE_DISCONNECTED
import com.android.billingclient.api.BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesResult
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.consumePurchase
import com.android.billingclient.api.queryPurchasesAsync

internal class CoffeePurchaseRecoveryWorker(appContext: Context, workerParams: WorkerParameters) : CoroutineWorker(appContext, workerParams) {
	override suspend fun doWork(): Result {
		val client = applicationContext.createCoffeeBillingClient { result, purchases ->
			if (result.responseCode == OK) {
				purchases.orEmpty().queuePaidCoffeeRecovery { enqueueCoffeeRecovery(applicationContext, it) }
			}
		}

		return try {
			client.recoverCoffeePurchases(checkNotNull(inputData.getString(PURCHASE_KEY)))
		} finally {
			client.endConnection()
		}
	}
}

internal fun enqueueCoffeeRecovery(context: Context, purchaseKey: String) {
	// Give the in-session consumption attempts a head start.
	val request = OneTimeWorkRequestBuilder<CoffeePurchaseRecoveryWorker>()
		.setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
		.setInputData(workDataOf(PURCHASE_KEY to purchaseKey))
		.setInitialDelay(10, TimeUnit.SECONDS)
		.build()

	WorkManager.getInstance(context).enqueueUniqueWork("coffee-recovery-$purchaseKey", ExistingWorkPolicy.KEEP, request)
}

internal suspend fun BillingClient.recoverCoffeePurchases(purchaseKey: String) = coffeeReconciliation.withLock {
	val connection = connectForCoffee()
	if (connection != OK) {
		return@withLock connection.recoveryFailure()
	}

	val inventory = queryCoffeeInventory()
	val purchases = inventory.ownedPurchases() ?: return@withLock inventory.billingResult.responseCode.recoveryFailure()
	val purchase = purchases.find { it.isPaidCoffee() && it.coffeeRecoveryKey() == purchaseKey } ?: return@withLock Result.success()
	val params = ConsumeParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build()
	val response = consumePurchase(params).billingResult.responseCode

	when (response) {
		OK -> {
			CoffeeRecoveryReceipt.recordConsumption(purchaseKey)
			Result.success()
		}

		ITEM_NOT_OWNED -> Result.retry()
		else -> response.recoveryFailure()
	}
}

internal fun Context.createCoffeeBillingClient(listener: PurchasesUpdatedListener) = BillingClient.newBuilder(this)
	.setListener(listener)
	.enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
	.enableAutoServiceReconnection()
	.build()

internal suspend fun BillingClient.connectForCoffee(): Int {
	if (isReady) {
		return OK
	}

	val connected = CompletableDeferred<Int>()
	startConnection(
		object : BillingClientStateListener {
			override fun onBillingSetupFinished(result: BillingResult) {
				connected.complete(result.responseCode)
			}

			override fun onBillingServiceDisconnected() = Unit
		}
	)

	return connected.await()
}

internal suspend fun BillingClient.queryCoffeeInventory() = queryPurchasesAsync(COFFEE_PURCHASES_QUERY)

internal fun PurchasesResult.ownedPurchases() = if (billingResult.responseCode == OK) purchasesList else null

internal fun Purchase.isCoffee() = COFFEE_PRODUCT_ID in products

internal fun Purchase.isPaidCoffee() = purchaseState == Purchase.PurchaseState.PURCHASED && isCoffee()

internal fun Purchase.coffeeRecoveryKey() = MessageDigest.getInstance("SHA-256").digest(purchaseToken.encodeToByteArray()).toHexString()

internal fun List<Purchase>.queuePaidCoffeeRecovery(queueRecovery: (String) -> Unit) {
	for (purchase in this) {
		if (purchase.isPaidCoffee()) {
			queueRecovery(purchase.coffeeRecoveryKey())
		}
	}
}

internal fun Int.isRetryableCoffeeError() = this == ERROR || this == NETWORK_ERROR || this == SERVICE_DISCONNECTED || this == SERVICE_UNAVAILABLE

private fun Int.recoveryFailure() = if (isRetryableCoffeeError()) Result.retry() else Result.failure()

internal val coffeeReconciliation = Mutex()

internal class CoffeeRecoveryReceipt private constructor(val purchaseKey: String) {
	var confirmedOwned = false
	var consumed = false
		private set

	companion object {
		// Receipts belong to live checkouts and are accessed only under coffeeReconciliation.
		private val active = WeakHashMap<CoffeeRecoveryReceipt, Unit>()

		fun track(purchaseKey: String) = CoffeeRecoveryReceipt(purchaseKey).also { active[it] = Unit }

		fun recordConsumption(purchaseKey: String) {
			active.keys.removeAll { receipt ->
				if (receipt.purchaseKey == purchaseKey) {
					receipt.consumed = true
					true
				} else {
					false
				}
			}
		}
	}
}

internal const val COFFEE_PRODUCT_ID = "weatherd_coffee_tip"
private const val PURCHASE_KEY = "purchase_key"

private val COFFEE_PURCHASES_QUERY = QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()
