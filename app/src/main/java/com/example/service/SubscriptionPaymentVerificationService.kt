package com.example.service

import android.content.Context
import android.util.Log
import com.example.db.AppDatabase
import com.example.db.UserEntitlementDao
import com.example.db.UserEntitlementEntity
import com.example.model.PaymentProvider
import com.example.model.PaymentVerificationRequest
import com.example.model.PaymentVerificationResult
import com.example.util.FirebaseSyncManager
import com.example.util.TenantAuthManager
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class RazorpayOrderDetails(
    val orderId: String,
    val keyId: String,
    val amountRupees: Int,
    val amountPaise: Int,
    val currency: String,
    val planId: String,
    val planTitle: String
)

/**
 * Spark-compatible Subscription & Payment Verification Service.
 *
 * Security Invariants:
 * - Reads verified user entitlements directly from tenant-scoped Firestore `/entitlements`.
 * - Server-authoritative payment operations (Razorpay order creation, HMAC signature verification,
 *   and Admin subscription grant/revoke writes) require a trusted backend outside Firebase Spark
 *   Plan and fail closed instead of forging client-side entitlements.
 */
class SubscriptionPaymentVerificationService private constructor(
    private val context: Context,
    private val entitlementDao: UserEntitlementDao,
    private val firestoreOverride: FirebaseFirestore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    companion object {
        private const val TAG = "SubPaymentVerifier"
        const val ERROR_BACKEND_REQUIRED = "BACKEND_REQUIRED"

        @Volatile
        private var INSTANCE: SubscriptionPaymentVerificationService? = null

        fun getInstance(context: Context): SubscriptionPaymentVerificationService {
            return INSTANCE ?: synchronized(this) {
                val db = AppDatabase.getDatabase(context)
                INSTANCE ?: SubscriptionPaymentVerificationService(
                    context.applicationContext,
                    db.userEntitlementDao()
                ).also { INSTANCE = it }
            }
        }

        fun createForTesting(
            context: Context,
            entitlementDao: UserEntitlementDao,
            firestore: FirebaseFirestore? = null,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO
        ): SubscriptionPaymentVerificationService {
            return SubscriptionPaymentVerificationService(
                context = context,
                entitlementDao = entitlementDao,
                firestoreOverride = firestore,
                ioDispatcher = ioDispatcher
            )
        }
    }

    suspend fun createRazorpayOrderDetails(
        planId: String,
        amountRupees: Int,
        userId: String,
        appId: String,
        planTitle: String
    ): RazorpayOrderDetails = withContext(ioDispatcher) {
        val identity = requireIdentity(appId)
        if (identity.uid != userId) {
            throw SecurityException("The payment account no longer matches the signed-in user.")
        }
        throw SecurityException(
            "Server-verified Razorpay order creation requires a trusted backend service not available on Firebase Spark Plan."
        )
    }

    suspend fun createRazorpayOrder(
        planId: String,
        amountRupees: Int,
        userId: String,
        appId: String = TenantAuthManager.resolveActiveTenantBinding(context = context).internalAppTenantId
    ): String = createRazorpayOrderDetails(
        planId = planId,
        amountRupees = amountRupees,
        userId = userId,
        appId = appId,
        planTitle = ""
    ).orderId

    suspend fun verifyAndActivateSubscription(
        req: PaymentVerificationRequest
    ): PaymentVerificationResult = withContext(ioDispatcher) {
        try {
            if (req.provider != PaymentProvider.RAZORPAY) {
                return@withContext PaymentVerificationResult.Failed(
                    errorCode = "UNSUPPORTED_PROVIDER",
                    technicalReason = "Only server-verified Razorpay transactions are accepted here."
                )
            }
            val identity = requireIdentity(req.appId)
            if (req.userId != identity.uid) {
                return@withContext PaymentVerificationResult.Failed(
                    errorCode = "ACCOUNT_SCOPE_MISMATCH",
                    technicalReason = "The payment request does not match the authenticated Firebase UID."
                )
            }
            val paymentId = req.providerPaymentId.trim()
            val orderId = req.providerOrderId.trim()
            val signature = req.providerSignature?.trim().orEmpty()
            if (paymentId.isBlank() || orderId.isBlank() || signature.isBlank()) {
                return@withContext PaymentVerificationResult.Failed(
                    errorCode = "INVALID_PAYMENT_DATA",
                    technicalReason = "The Razorpay callback is incomplete."
                )
            }

            val existing = entitlementDao.getScopedEntitlementByPaymentId(
                identity.firebaseProjectId,
                identity.firebaseAuthTenantId,
                identity.appId,
                identity.uid,
                paymentId
            )
            if (existing != null && existing.isVerified && existing.status == "ACTIVE") {
                return@withContext PaymentVerificationResult.Duplicate(existing.transactionId)
            }

            PaymentVerificationResult.Failed(
                errorCode = ERROR_BACKEND_REQUIRED,
                userMessage = "Online payment signature verification requires a trusted backend service and is unavailable on Firebase Spark Plan.",
                technicalReason = "Razorpay HMAC-SHA256 verification and server entitlement issuance cannot be performed client-side without a trusted backend."
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Log.e(TAG, "Payment verification check failed.", error)
            PaymentVerificationResult.Failed(
                errorCode = ERROR_BACKEND_REQUIRED,
                userMessage = "Payment verification failed. No subscription was activated.",
                technicalReason = error.localizedMessage ?: "Trusted backend verification is required."
            )
        }
    }

    suspend fun isPremiumActive(
        appId: String = TenantAuthManager.resolveActiveTenantBinding(context = context).internalAppTenantId
    ): Boolean = withContext(ioDispatcher) {
        val identity = TenantAuthManager.currentAccountIdentity(appId, context) ?: return@withContext false
        entitlementDao.getScopedActiveEntitlementDirect(
            identity.firebaseProjectId,
            identity.firebaseAuthTenantId,
            identity.appId,
            identity.uid
        )?.let { it.isVerified && it.status == "ACTIVE" && it.expiryTimestamp > System.currentTimeMillis() } == true
    }

    fun getActiveSubscriptionFlow(
        appId: String = TenantAuthManager.resolveActiveTenantBinding(context = context).internalAppTenantId
    ): Flow<UserEntitlementEntity?> {
        val identity = TenantAuthManager.currentAccountIdentity(appId, context) ?: return flowOf(null)
        return entitlementDao.getScopedActiveEntitlementFlow(
            identity.firebaseProjectId,
            identity.firebaseAuthTenantId,
            identity.appId,
            identity.uid
        ).map { entitlement ->
            val current = TenantAuthManager.currentAccountIdentity(appId, context)
            entitlement?.takeIf {
                current == identity &&
                    it.isVerified &&
                    it.status == "ACTIVE" &&
                    it.expiryTimestamp > System.currentTimeMillis()
            }
        }
    }

    suspend fun getActiveSubscriptionDirect(
        appId: String = TenantAuthManager.resolveActiveTenantBinding(context = context).internalAppTenantId
    ): UserEntitlementEntity? = withContext(ioDispatcher) {
        val identity = TenantAuthManager.currentAccountIdentity(appId, context) ?: return@withContext null
        val db = firestoreOverride ?: FirebaseSyncManager.firestore
        val nowMs = System.currentTimeMillis()
        val snapshot = try {
            db.collection("entitlements")
                .whereEqualTo("appId", identity.appId)
                .whereEqualTo("userId", identity.uid)
                .whereEqualTo("firebaseAuthTenantId", identity.firebaseAuthTenantId)
                .whereEqualTo("firebaseProjectId", identity.firebaseProjectId)
                .whereEqualTo("status", "ACTIVE")
                .whereEqualTo("isVerified", true)
                .get()
                .await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Unable to query Firestore entitlements directly: ${e.message}")
            return@withContext null
        }

        val validDoc = snapshot.documents
            .filter { doc ->
                val data = doc.data ?: return@filter false
                val expiry = (data["expiryTimestamp"] as? Number)?.toLong() ?: 0L
                val txId = data["transactionId"] as? String ?: doc.id
                txId.isNotBlank() &&
                    expiry > nowMs &&
                    data["appId"] == identity.appId &&
                    data["userId"] == identity.uid &&
                    data["firebaseAuthTenantId"] == identity.firebaseAuthTenantId &&
                    data["firebaseProjectId"] == identity.firebaseProjectId &&
                    data["isVerified"] == true &&
                    data["status"] == "ACTIVE"
            }
            .maxByOrNull { doc -> (doc.getLong("expiryTimestamp") ?: 0L) }

        if (validDoc == null) {
            entitlementDao.revokeScopedEntitlements(
                identity.firebaseProjectId,
                identity.firebaseAuthTenantId,
                identity.appId,
                identity.uid,
                nowMs
            )
            return@withContext null
        }

        val remote = validDoc.data ?: return@withContext null
        val expiryTimestamp = remote.long("expiryTimestamp")
        val startDate = remote.long("startDate").takeIf { it > 0L } ?: nowMs
        val entitlement = UserEntitlementEntity(
            transactionId = remote.string("transactionId").ifBlank { validDoc.id },
            appId = identity.appId,
            userId = identity.uid,
            firebaseProjectId = identity.firebaseProjectId,
            firebaseAuthTenantId = identity.firebaseAuthTenantId,
            planId = remote.string("planId"),
            planTitle = remote.string("planTitle"),
            provider = remote.string("provider"),
            gateway = remote.string("provider").ifBlank { "SERVER_VERIFIED" },
            providerPaymentId = remote.string("providerPaymentId").ifBlank { null },
            providerOrderId = remote.string("providerOrderId").ifBlank { null },
            amountRupees = remote.int("amountRupees"),
            amount = remote.int("amountRupees").toDouble(),
            currency = remote.string("currency").ifBlank { "INR" },
            isVerified = true,
            purchaseTimestamp = startDate,
            startDate = startDate,
            expiryTimestamp = expiryTimestamp,
            expiryDate = expiryTimestamp,
            status = "ACTIVE",
            isAdminGranted = remote["isAdminGranted"] == true
        )
        entitlementDao.insertEntitlement(entitlement)
        entitlement
    }

    fun getAllTransactionsFlow(): Flow<List<UserEntitlementEntity>> {
        val identity = TenantAuthManager.currentAccountIdentity(context = context) ?: return emptyFlow()
        return entitlementDao.getAllEntitlementsFlow().map { transactions ->
            val current = TenantAuthManager.currentAccountIdentity(identity.appId, context)
            if (current != identity) emptyList() else transactions.filter {
                it.firebaseProjectId == identity.firebaseProjectId &&
                    it.firebaseAuthTenantId == identity.firebaseAuthTenantId &&
                    it.appId == identity.appId
            }
        }
    }

    suspend fun getAllTransactionsDirect(): List<UserEntitlementEntity> = withContext(ioDispatcher) {
        val identity = TenantAuthManager.currentAccountIdentity(context = context) ?: return@withContext emptyList()
        entitlementDao.getScopedEntitlementsForUser(
            identity.firebaseProjectId,
            identity.firebaseAuthTenantId,
            identity.appId,
            identity.uid
        )
    }

    suspend fun grantAdminSubscription(
        userId: String,
        planTitle: String,
        durationDays: Int,
        adminEmail: String,
        appId: String = TenantAuthManager.resolveActiveTenantBinding(context = context).internalAppTenantId
    ): UserEntitlementEntity = manageAdminSubscription(
        userId = userId,
        planTitle = planTitle,
        durationDays = durationDays,
        action = "GRANT",
        reason = "Granted by administrator",
        appId = appId
    )

    suspend fun manageAdminSubscription(
        userId: String,
        planTitle: String,
        durationDays: Int,
        action: String,
        reason: String,
        appId: String = TenantAuthManager.resolveActiveTenantBinding(context = context).internalAppTenantId
    ): UserEntitlementEntity = withContext(ioDispatcher) {
        requireIdentity(appId)
        throw SecurityException(
            "Server-authoritative Admin subscription grants and revocations require a trusted backend service not available on Firebase Spark Plan."
        )
    }

    private suspend fun requireIdentity(appId: String) =
        TenantAuthManager.currentAccountIdentity(appId, context)
            ?: throw SecurityException("A verified account in this Firebase tenant is required.")

    private fun Map<*, *>.string(key: String): String = this[key] as? String ?: ""
    private fun Map<*, *>.int(key: String): Int = (this[key] as? Number)?.toInt() ?: 0
    private fun Map<*, *>.long(key: String): Long = (this[key] as? Number)?.toLong() ?: 0L
}
