package com.arn.scrobble.billing

import com.arn.scrobble.api.github.AccessTokenResult
import com.arn.scrobble.api.github.DeviceCodeResult
import com.arn.scrobble.api.github.GithubSponsorClient
import com.arn.scrobble.api.license.LicenseCheckResponse
import com.arn.scrobble.api.license.LicenseChecker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds


class BillingRepository(
    override val scope: CoroutineScope,
    override val receipt: Flow<Pair<String?, String?>>,
    private val lastCheckTime: Flow<Long>,
    private val setLastCheckTime: suspend (Long) -> Unit,
    private val setReceipt: suspend (String?, String?) -> Unit,

    private val httpPost: suspend (url: String, formParameters: Map<String, String>, body: String) -> String,
    private val deviceIdentifier: () -> String,
    private val openInBrowser: (url: String) -> Unit,
    context: Any?,
) : BaseBillingRepository() {

    override val formattedPrice = flowOf("$5")
    override val purchaseMethods = listOf(
        PurchaseMethod(
            displayName = "Github Sponsors",
            displayDesc = "No fees, Uses Stripe",
            link = "https://github.com/sponsors/kawaiiDango?frequency=one-time"
        ),
        PurchaseMethod(
            displayName = "Ko-fi",
            displayDesc = "Uses PayPal",
            mailNotice = true,
            link = "https://ko-fi.com/kawaiiDango"
        ),
        PurchaseMethod(
            displayName = "BuyMeACoffee",
            displayDesc = "Uses Stripe",
            mailNotice = true,
            link = "https://buymeacoffee.com/kawaiidango"
        )
    )

    override val isNonPlay = true
    private val serverUrl = "https://license-sever.kawaiidango.workers.dev"

    override fun initBillingClient() {
    }

    override fun startDataSourceConnections() {
    }

    override fun endDataSourceConnections() {
    }

    override suspend fun queryPurchasesAsync() {
        val (receipt, _) = receipt.first()
        receipt ?: return
        checkAndStoreLicense(receipt)
    }

    override suspend fun checkAndStoreLicense(receipt: String) {
    }

    override fun verifyPurchase(data: String, signature: String?) = true

    override fun launchBillingFlow(purchaseMethod: PurchaseMethod, activity: Any?) {
        purchaseMethod.link?.let { openInBrowser(it) }
    }

    override suspend fun githubOauthFlow() {
        val client = GithubSponsorClient(
            httpPost = httpPost,
            url = "$serverUrl/license/github",
            sku = productId
        )

        when (val res = client.requestDeviceCode()) {
            is DeviceCodeResult.Success -> {
                _licenseError.emit(
                    LicenseError.CodeInputRequired(
                        res.code.userCode,
                        res.code.verificationUri
                    )
                )

                when (val tokenRes = client.awaitAccessToken(res.code)) {
                    is AccessTokenResult.Success -> {
                        val claimResp = runCatching {
                            client.claimLicense(
                                tokenRes.accessToken,
                                deviceIdentifier()
                            )
                        }
                        processLicenseCheckResponse(claimResp)
                    }

                    is AccessTokenResult.Failed ->
                        throw IllegalStateException(tokenRes.reason)
                }
            }

            is DeviceCodeResult.Failed -> throw IllegalStateException(res.reason)
        }
    }

}
