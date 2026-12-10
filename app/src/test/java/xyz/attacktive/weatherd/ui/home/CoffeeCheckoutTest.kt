package xyz.attacktive.weatherd.ui.home

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import androidx.work.ListenableWorker.Result
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode.ERROR
import com.android.billingclient.api.BillingClient.BillingResponseCode.ITEM_NOT_OWNED
import com.android.billingclient.api.BillingClient.BillingResponseCode.OK
import com.android.billingclient.api.BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE
import com.android.billingclient.api.BillingClient.BillingResponseCode.USER_CANCELED
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.ConsumeResponseListener
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.ProductDetailsResponseListener
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.Purchase.PurchaseState.PENDING
import com.android.billingclient.api.Purchase.PurchaseState.PURCHASED
import com.android.billingclient.api.PurchasesResponseListener
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsResult
import com.android.billingclient.api.QueryPurchasesParams
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoffeeCheckoutTest {
	@Test
	fun unavailableProductDoesNotExposeCheckout() = runTest {
		val play = Play().apply { offers = emptyList() }
		val checkout = play.checkout(this)

		checkout.refresh()
		advanceUntilIdle()

		assertSame(CoffeeCheckoutState.Unavailable, checkout.state.value)
	}

	@Test
	fun pendingCoffeeBlocksCheckoutWithoutConsumption() = runTest {
		val play = Play()
		play.purchases += purchase("weatherd_coffee_tip", "pending-coffee", PENDING)
		play.purchases += purchase("unrelated_product", "unrelated-order", PURCHASED)
		val checkout = play.checkout(this)

		checkout.refresh()
		advanceUntilIdle()

		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)
		assertEquals(listOf("pending-coffee", "unrelated-order"), play.purchases.map { it.purchaseToken })
		assertTrue(play.consumptionAttempts.isEmpty())
	}

	@Test
	fun resumedPurchaseBecomesAvailableAgainAfterConsumption() = runTest {
		val play = Play()
		val checkout = play.checkout(this)
		checkout.refresh()
		advanceUntilIdle()

		checkout.launch(onFailure = { fail("Play accepted checkout") }) { _, _ -> result(OK) }
		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)

		play.purchases += purchase("weatherd_coffee_tip", "previous-coffee", PURCHASED)

		checkout.refresh()
		advanceUntilIdle()

		assertTrue(play.purchases.isEmpty())
		assertEquals(listOf("previous-coffee"), play.consumptionAttempts)
		assertTrue(checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun delayedCallbackForConsumedOrderDoesNotBlockAnotherPurchase() = runTest {
		val play = Play()
		val paid = purchase("weatherd_coffee_tip", "already-consumed", PURCHASED)
		play.purchases += paid
		val checkout = play.checkout(this)
		checkout.refresh()
		advanceUntilIdle()

		play.listener.onPurchasesUpdated(result(OK), listOf(paid))
		advanceUntilIdle()

		assertTrue(play.purchases.isEmpty())
		assertTrue(checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun delayedCallbackForConsumedOrderDoesNotUnlockNewCheckout() = runTest {
		val play = Play()
		val paid = purchase("weatherd_coffee_tip", "previous-order", PURCHASED)
		play.purchases += paid
		val checkout = play.checkout(this)
		checkout.refresh()
		advanceUntilIdle()

		checkout.launch(onFailure = { fail("Play accepted checkout") }) { _, _ -> result(OK) }
		play.staleInventory = listOf(paid)
		play.listener.onPurchasesUpdated(result(OK), listOf(paid))
		advanceUntilIdle()

		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)
	}

	@Test
	fun itemNotOwnedDoesNotReopenCheckoutWhenInventoryStillHasTheOrder() = runTest {
		val play = Play().apply { consumeCode = ITEM_NOT_OWNED }
		val paid = purchase("weatherd_coffee_tip", "still-owned", PURCHASED)
		play.purchases += paid
		val checkout = play.checkout(this)

		checkout.refresh()
		advanceUntilIdle()

		assertEquals(listOf(paid), play.purchases)
		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)
	}

	@Test
	fun failedConsumptionBlocksCheckoutUntilRecovered() = runTest {
		val play = Play().apply { consumeCode = SERVICE_UNAVAILABLE }
		play.purchases += purchase("weatherd_coffee_tip", "paid-coffee", PURCHASED)
		val checkout = play.checkout(this)

		checkout.refresh()
		advanceUntilIdle()

		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)
		assertEquals(listOf("paid-coffee"), play.purchases.map { it.purchaseToken })

		play.consumeCode = OK
		checkout.refresh()
		advanceUntilIdle()

		assertTrue(play.purchases.isEmpty())
		assertTrue(checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun duplicateTapIsIgnoredAndCancellationReopensCheckout() = runTest {
		val play = Play()
		val checkout = play.checkout(this)
		var launchedSheets = 0
		val openSheet = { _: BillingClient, _: CoffeeCheckoutState.Available ->
			launchedSheets++
			result(OK)
		}

		checkout.refresh()
		advanceUntilIdle()

		checkout.launch(onFailure = { fail("Play accepted checkout") }, open = openSheet)
		checkout.refresh()
		advanceUntilIdle()

		checkout.launch(onFailure = { fail("A duplicate tap is not a launch failure") }, open = openSheet)

		assertEquals(1, launchedSheets)
		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)

		play.listener.onPurchasesUpdated(result(USER_CANCELED), emptyList())
		advanceUntilIdle()

		assertTrue(play.consumptionAttempts.isEmpty())
		assertTrue(checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun reconnectCallbackCanReportSetupAgain() = runTest {
		val play = Play().apply { ready = false }
		val checkout = play.checkout(this)
		checkout.refresh()
		runCurrent()

		play.ready = true
		play.connection.onBillingSetupFinished(result(OK))
		advanceUntilIdle()

		play.connection.onBillingServiceDisconnected()
		play.connection.onBillingSetupFinished(result(OK))

		assertTrue(checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun paidCallbackIsConsumedEvenWhenInventoryQueryFails() = runTest {
		val play = Play()
		val checkout = play.checkout(this)
		val paid = purchase("weatherd_coffee_tip", "just-paid", PURCHASED)
		play.purchases += paid
		play.inventoryCode = SERVICE_UNAVAILABLE
		play.consumeCode = SERVICE_UNAVAILABLE

		play.listener.onPurchasesUpdated(result(OK), listOf(paid))
		runCurrent()

		assertEquals(listOf("just-paid"), play.consumptionAttempts)
		assertEquals(listOf(paid), play.purchases)

		play.consumeCode = OK
		play.inventoryCode = OK
		advanceUntilIdle()

		assertEquals(listOf("just-paid", "just-paid"), play.consumptionAttempts)
		assertTrue(play.purchases.isEmpty())
		assertTrue(checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun checkoutReopensWhenInventoryRecoversDuringDuplicateCallback() = runTest {
		val play = Play().apply { inventoryCode = SERVICE_UNAVAILABLE }
		val checkout = play.checkout(this)
		val oldOrder = purchase("weatherd_coffee_tip", "already-consumed", PURCHASED)

		play.listener.onPurchasesUpdated(result(OK), listOf(oldOrder))
		runCurrent()
		play.inventoryCode = OK
		advanceUntilIdle()

		assertTrue(checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun paidOrderRecoversWithoutPreviewAfterConsumptionRetriesFail() = runTest {
		val play = Play().apply { consumeCode = SERVICE_UNAVAILABLE }
		val paid = purchase("weatherd_coffee_tip", "paid-coffee", PURCHASED)
		val pending = purchase("weatherd_coffee_tip", "pending-coffee", PENDING)
		val unrelated = purchase("unrelated_product", "unrelated-order", PURCHASED)
		play.purchases += listOf(paid, pending, unrelated)
		val preview = CoroutineScope(coroutineContext + Job())
		var queuedKey: String? = null
		play.checkout(preview) { queuedKey = it }

		play.listener.onPurchasesUpdated(result(OK), listOf(paid))
		val recoveryKey = checkNotNull(queuedKey)

		runCurrent()

		assertEquals(listOf("paid-coffee"), play.consumptionAttempts)

		advanceUntilIdle()
		preview.cancel()

		assertEquals(listOf(paid, pending, unrelated), play.purchases)

		play.consumeCode = ERROR

		assertEquals(Result.retry(), play.client().recoverCoffeePurchases(recoveryKey))

		play.consumeCode = OK
		val newerOrder = purchase("weatherd_coffee_tip", "newer-order", PURCHASED)
		play.purchases += newerOrder

		assertEquals(Result.success(), play.client().recoverCoffeePurchases(recoveryKey))
		assertEquals(listOf(pending, unrelated, newerOrder), play.purchases)
	}

	@Test
	fun backgroundConsumptionReopensTheSameCheckoutOnResume() = runTest {
		val play = Play()
		var queuedKey: String? = null
		val checkout = play.checkout(this) { queuedKey = it }
		checkout.refresh()
		advanceUntilIdle()
		checkout.launch(onFailure = { fail("Play accepted checkout") }) { _, _ -> result(OK) }

		val paid = purchase("weatherd_coffee_tip", "paid-coffee", PURCHASED)
		play.purchases += paid
		play.consumeCode = SERVICE_UNAVAILABLE
		play.listener.onPurchasesUpdated(result(OK), listOf(paid))
		advanceUntilIdle()

		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)
		assertEquals(listOf(paid), play.purchases)

		play.consumeCode = OK

		assertEquals(Result.success(), play.client().recoverCoffeePurchases(checkNotNull(queuedKey)))
		assertTrue(play.purchases.isEmpty())

		play.inventoryCode = SERVICE_UNAVAILABLE
		checkout.refresh()
		advanceUntilIdle()

		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)

		play.inventoryCode = OK
		checkout.refresh()
		advanceUntilIdle()

		assertTrue(checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun checkoutRetainsEarlierOwnershipWhenFinalLookupFails() = runTest {
		assertCheckoutAfterInventoryOutage(initialLookupSucceeds = true, workerConsumes = false, expectedAvailable = true)
	}

	@Test
	fun workerConsumptionRecoversCheckoutWhenAllForegroundLookupsFail() = runTest {
		assertCheckoutAfterInventoryOutage(initialLookupSucceeds = false, workerConsumes = true, expectedAvailable = true)
	}

	@Test
	fun workerFindingNoOrderDoesNotUnlockAnUnconfirmedCheckout() = runTest {
		assertCheckoutAfterInventoryOutage(initialLookupSucceeds = false, workerConsumes = false, expectedAvailable = false)
	}

	private suspend fun TestScope.assertCheckoutAfterInventoryOutage(initialLookupSucceeds: Boolean, workerConsumes: Boolean, expectedAvailable: Boolean) {
		val play = Play()
		var queuedKey: String? = null
		val checkout = play.checkout(this) { queuedKey = it }
		checkout.refresh()
		advanceUntilIdle()
		checkout.launch(onFailure = { fail("Play accepted checkout") }) { _, _ -> result(OK) }

		val paid = purchase("weatherd_coffee_tip", "reported-paid", PURCHASED)
		play.purchases += paid
		play.consumeCode = SERVICE_UNAVAILABLE
		if (!initialLookupSucceeds) {
			play.inventoryCode = SERVICE_UNAVAILABLE
		}

		play.listener.onPurchasesUpdated(result(OK), listOf(paid))
		runCurrent()
		play.inventoryCode = SERVICE_UNAVAILABLE
		advanceUntilIdle()

		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)
		assertEquals(listOf(paid), play.purchases)

		play.inventoryCode = OK
		play.consumeCode = OK
		if (!workerConsumes) {
			play.purchases.clear()
		}

		assertEquals(Result.success(), play.client().recoverCoffeePurchases(checkNotNull(queuedKey)))
		assertTrue(play.purchases.isEmpty())

		checkout.refresh()
		advanceUntilIdle()

		assertEquals(expectedAvailable, checkout.state.value is CoffeeCheckoutState.Available)
	}

	@Test
	fun delayedCallbackWithFailedConsumptionDoesNotReleaseNewerCheckout() = runTest {
		val play = Play()
		val checkout = play.checkout(this)
		checkout.refresh()
		advanceUntilIdle()
		checkout.launch(onFailure = { fail("Play accepted checkout") }) { _, _ -> result(OK) }

		val oldOrder = purchase("weatherd_coffee_tip", "already-consumed", PURCHASED)
		play.staleInventory = listOf(oldOrder)
		play.consumeCode = SERVICE_UNAVAILABLE
		play.listener.onPurchasesUpdated(result(OK), listOf(oldOrder))
		advanceUntilIdle()
		checkout.refresh()
		advanceUntilIdle()

		assertSame(CoffeeCheckoutState.Busy, checkout.state.value)
	}

	private class Play {
		var offers = listOf(coffeeDetails())
		val purchases = mutableListOf<Purchase>()
		val consumptionAttempts = mutableListOf<String>()
		var ready = true
		var inventoryCode = OK
		var staleInventory: List<Purchase>? = null
		var consumeCode = OK
		lateinit var listener: PurchasesUpdatedListener
		lateinit var connection: BillingClientStateListener

		fun client() = mockk<BillingClient> {
			every { isReady } answers { ready }
			every { startConnection(any()) } answers { connection = firstArg() }

			every { queryProductDetailsAsync(any(), any()) } answers {
				secondArg<ProductDetailsResponseListener>().onProductDetailsResponse(result(OK), QueryProductDetailsResult.create(offers, emptyList()))
			}

			every { queryPurchasesAsync(any<QueryPurchasesParams>(), any()) } answers {
				val snapshot = staleInventory ?: purchases.toList()
				staleInventory = null
				secondArg<PurchasesResponseListener>().onQueryPurchasesResponse(result(inventoryCode), if (inventoryCode == OK) snapshot else emptyList())
			}

			every { consumeAsync(any(), any()) } answers {
				val token = firstArg<ConsumeParams>().purchaseToken
				consumptionAttempts += token
				val code = if (consumeCode == OK && !purchases.removeAll { it.purchaseToken == token }) ITEM_NOT_OWNED else consumeCode

				secondArg<ConsumeResponseListener>().onConsumeResponse(result(code), token)
			}
		}

		fun checkout(scope: CoroutineScope, queueRecovery: (String) -> Unit = {}) = CoffeeCheckout(scope, queueRecovery) {
			listener = it
			client()
		}
	}

	private companion object {
		fun coffeeDetails() = mockk<ProductDetails> {
			val buy = mockk<ProductDetails.OneTimePurchaseOfferDetails> {
				every { offerToken } returns "coffee-buy-offer"
			}

			every { productType } returns BillingClient.ProductType.INAPP
			every { productId } returns "weatherd_coffee_tip"
			every { oneTimePurchaseOfferDetails } returns buy
		}

		fun purchase(product: String, token: String, state: Int) = mockk<Purchase> {
			every { products } returns listOf(product)
			every { purchaseToken } returns token
			every { purchaseState } returns state
		}

		fun result(code: Int) = BillingResult.newBuilder().setResponseCode(code).build()
	}
}
