package com.athletebridge.android.data.repository

import com.android.billingclient.api.AccountIdentifiers
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.athletebridge.android.data.model.CoachTier
import com.athletebridge.android.testutil.FakeFirestore
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BillingRepositoryTest {

    private val fake = FakeFirestore()
    private lateinit var repo: BillingRepository
    /** Coaches whose subscription this device's Play account has held (the repository keeps this on the device). */
    private val holders = mutableSetOf<String>()

    @Before
    fun setUp() {
        mockkStatic(BillingClient::class)
        val builder = mockk<BillingClient.Builder>()
        every { BillingClient.newBuilder(any()) } returns builder
        every { builder.setListener(any()) } returns builder
        every { builder.enableAutoServiceReconnection() } returns builder
        every { builder.enablePendingPurchases(any()) } returns builder
        every { builder.build() } returns mockk(relaxed = true)
        repo = spyk(BillingRepository(mockk(relaxed = true), fake.instance))
        every { repo.holdsSubscription(any()) } answers { firstArg<String>() in holders }
        every { repo.markHoldsSubscription(any(), any()) } answers {
            if (secondArg()) holders += firstArg<String>() else holders -= firstArg<String>()
        }
    }

    @After
    fun tearDown() = unmockkAll()

    /** An active subscription; [buyer] is the account id it recorded at purchase (null: bought before that). */
    private fun activeSubscription(productId: String, buyer: String? = BillingRepository.accountIdFor("c1")): Purchase = mockk {
        every { products } returns listOf(productId)
        every { purchaseState } returns Purchase.PurchaseState.PURCHASED
        every { accountIdentifiers } returns buyer?.let { id -> mockk<AccountIdentifiers> { every { obfuscatedAccountId } returns id } }
    }

    /**
     * [source] is how the coach's current tier was granted: "play" for a Google Play subscription
     * (what the sync itself records), null for App Store / Stripe / comp. [active] null = Play unreachable.
     */
    private fun tierAfterSync(
        startingTier: String,
        active: List<Purchase>?,
        source: String? = BillingRepository.PLAY_SOURCE
    ): Any? = runBlocking {
        fake.seed("coaches/c1", buildMap {
            put("subscriptionTier", startingTier)
            source?.let { put("subscriptionSource", it) }
        })
        coEvery { repo.queryActiveSubscriptions() } returns active
        repo.syncSubscriptionTierFromPlay("c1")
        fake.doc("coaches/c1")!!["subscriptionTier"]
    }

    /** Syncs again without reseeding the coach. */
    private fun syncAgain(active: List<Purchase>?): Any? = runBlocking {
        coEvery { repo.queryActiveSubscriptions() } returns active
        repo.syncSubscriptionTierFromPlay("c1")
        fake.doc("coaches/c1")!!["subscriptionTier"]
    }

    @Test
    fun `Play product ids map to coach tiers`() {
        assertEquals(CoachTier.PRO, repo.productToTier(BillingRepository.PRODUCT_PRO))
        assertEquals(CoachTier.PLUS, repo.productToTier(BillingRepository.PRODUCT_PLUS))
        assertEquals(CoachTier.FREE, repo.productToTier("something_else"))
    }

    @Test
    fun `an active Pro subscription syncs Pro`() {
        assertEquals("pro", tierAfterSync("free", listOf(activeSubscription(BillingRepository.PRODUCT_PRO))))
    }

    @Test
    fun `a lapsed Play subscription drops the coach back to free on the device that held it`() {
        assertEquals("pro", tierAfterSync("free", listOf(activeSubscription(BillingRepository.PRODUCT_PRO))))
        assertTrue("c1" in holders)
        assertEquals("free", syncAgain(emptyList()))
        assertEquals(null, fake.doc("coaches/c1")!!["subscriptionSource"])
        assertFalse("c1" in holders)
    }

    @Test
    fun `a device whose Play account never held the subscription doesn't downgrade the coach`() {
        // e.g. the coach's tablet, signed in to another Google account: Play reports nothing, which proves nothing
        assertEquals("pro", tierAfterSync("pro", emptyList()))
    }

    @Test
    fun `another coach's subscription on this device isn't yours`() {
        // c1 signs in on c2's phone, where c2 bought Pro
        val theirs = listOf(activeSubscription(BillingRepository.PRODUCT_PRO, buyer = BillingRepository.accountIdFor("c2")))
        assertEquals("free", tierAfterSync("free", theirs, source = null))
        assertFalse("c1" in holders)
        // ...and it doesn't count as c1's either when c1 already has a Play tier
        assertEquals("plus", tierAfterSync("plus", theirs))
    }

    @Test
    fun `a purchase from before buyers were recorded only confirms a Play tier the coach already has`() {
        val unattributed = listOf(activeSubscription(BillingRepository.PRODUCT_PRO, buyer = null))
        // Not enough to grant a tier: it could be anyone's who used this Google account
        assertEquals("free", tierAfterSync("free", unattributed, source = null))
        assertEquals("plus", tierAfterSync("plus", unattributed))
        assertFalse("c1" in holders)
        // It does confirm the matching Play tier, so this device can later notice the lapse
        assertEquals("pro", tierAfterSync("pro", unattributed))
        assertTrue("c1" in holders)
        assertEquals("free", syncAgain(emptyList()))
    }

    @Test
    fun `when Plus and Pro are both active the coach gets Pro`() {
        val both = listOf(
            activeSubscription(BillingRepository.PRODUCT_PLUS),
            activeSubscription(BillingRepository.PRODUCT_PRO)
        )
        assertEquals("pro", tierAfterSync("free", both))
    }

    @Test
    fun `a coach billed through the App Store or Stripe is never downgraded by an Android device`() {
        holders += "c1"
        assertEquals("pro", tierAfterSync("pro", emptyList(), source = null))
    }

    @Test
    fun `a leftover Play subscription never lowers a tier paid for elsewhere`() {
        // e.g. upgraded to Pro on the web (Stripe) but still has an old Play Plus subscription
        assertEquals("pro", tierAfterSync("pro", listOf(activeSubscription(BillingRepository.PRODUCT_PLUS)), source = null))
    }

    @Test
    fun `nothing changes when Google Play can't be reached`() {
        holders += "c1"
        assertEquals("pro", tierAfterSync("pro", active = null))
    }

    @Test
    fun `a Play subscription is tagged so a later lapse can be detected`() {
        tierAfterSync("free", listOf(activeSubscription(BillingRepository.PRODUCT_PLUS)), source = null)
        assertEquals(BillingRepository.PLAY_SOURCE, fake.doc("coaches/c1")!!["subscriptionSource"])
        assertEquals("plus", fake.doc("coaches/c1")!!["subscriptionTier"])
    }

    @Test
    fun `a purchase records a one-way hash of the coach's uid as the buyer`() = runBlocking {
        mockkStatic(BillingFlowParams::class, BillingFlowParams.ProductDetailsParams::class)
        val detailsBuilder = mockk<BillingFlowParams.ProductDetailsParams.Builder>(relaxed = true)
        every { BillingFlowParams.ProductDetailsParams.newBuilder() } returns detailsBuilder
        every { detailsBuilder.setProductDetails(any()) } returns detailsBuilder
        every { detailsBuilder.setOfferToken(any()) } returns detailsBuilder
        val flowBuilder = mockk<BillingFlowParams.Builder>(relaxed = true)
        every { BillingFlowParams.newBuilder() } returns flowBuilder
        every { flowBuilder.setProductDetailsParamsList(any()) } returns flowBuilder
        every { flowBuilder.setObfuscatedAccountId(any()) } returns flowBuilder
        coEvery { repo.connect() } returns true
        val product = mockk<ProductDetails> { every { subscriptionOfferDetails } returns null }

        repo.launchPurchaseFlow(mockk(relaxed = true), product, "c1")

        verify { flowBuilder.setObfuscatedAccountId(BillingRepository.accountIdFor("c1")) }
        val id = BillingRepository.accountIdFor("c1")
        assertEquals(64, id.length) // Play's limit for the field
        assertNotEquals("c1", id)
        assertEquals(id, BillingRepository.accountIdFor("c1"))
        assertNotEquals(id, BillingRepository.accountIdFor("c2"))
    }
}
