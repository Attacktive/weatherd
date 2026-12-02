package xyz.attacktive.weatherd.ui.home

import javax.inject.Inject
import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.PendingPurchasesParams
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext

@HiltViewModel
internal class CoffeeBillingViewModel @Inject constructor(@ApplicationContext context: Context) : ViewModel() {
	val checkout = CoffeeCheckout(viewModelScope) { listener ->
		BillingClient.newBuilder(context)
			.setListener(listener)
			.enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
			.enableAutoServiceReconnection()
			.build()
	}

	fun launch(activity: Activity, onFailure: () -> Unit) = checkout.launch(onFailure) { client, offer ->
		val product = BillingFlowParams.ProductDetailsParams.newBuilder()
			.setProductDetails(offer.details)
			.setOfferToken(offer.offerToken)
			.build()

		val params = BillingFlowParams.newBuilder()
			.setProductDetailsParamsList(listOf(product))
			.build()

		client.launchBillingFlow(activity, params)
	}

	override fun onCleared() = checkout.close()
}
