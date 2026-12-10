package xyz.attacktive.weatherd.ui.home

import javax.inject.Inject
import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.android.billingclient.api.BillingFlowParams
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext

@HiltViewModel
internal class CoffeeBillingViewModel @Inject constructor(@ApplicationContext context: Context) : ViewModel() {
	val checkout = CoffeeCheckout(viewModelScope, { enqueueCoffeeRecovery(context, it) }) { listener ->
		context.createCoffeeBillingClient(listener)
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
