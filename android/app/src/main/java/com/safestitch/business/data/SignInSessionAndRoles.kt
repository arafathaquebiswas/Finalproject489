package com.safestitch.business.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.safestitch.business.BuildConfig
import kotlinx.serialization.json.JsonObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// ========================================================================
// SIGN-IN SESSION & ROLES START
// Saved sign-in, the signed-in person, roles and permissions.
// ========================================================================

/**
 * What the phone remembers between launches. The sign-in token is encrypted with a key that
 * lives in the Android Keystore and never leaves the device; app backups are disabled.
 */
class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString("server", null)?.ifBlank { null } ?: BuildConfig.DEFAULT_API_URL
        set(value) = prefs.edit { putString("server", value.trim().trimEnd('/')) }

    val token: String?
        get() = prefs.getString("token", null)?.let { TokenCipher.decrypt(it) }

    val userId: Int?
        get() = prefs.getInt("user", 0).takeIf { it > 0 }

    var lastUsername: String
        get() = prefs.getString("last_username", "") ?: ""
        set(value) = prefs.edit { putString("last_username", value) }

    var pushToken: String?
        get() = prefs.getString("push_token", null)
        set(value) = prefs.edit { putString("push_token", value) }

    /** The last /me/ answer, so the app opens offline with the right role and businesses. */
    var meJson: String?
        get() = prefs.getString("me", null)
        set(value) = prefs.edit { putString("me", value) }

    fun save(token: String, me: Me) {
        prefs.edit {
            putString("token", TokenCipher.encrypt(token))
            putInt("user", me.id)
            putString("me", me.raw.toString())
            putString("last_username", me.username)
        }
    }

    fun clear() {
        prefs.edit {
            remove("token")
            remove("user")
            remove("me")
            remove("push_token")
        }
    }
}

object TokenCipher {
    private const val ALIAS = "safestitch_session_key"
    private const val TRANSFORM = "AES/GCM/NoPadding"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    /** null when the stored value cannot be read (for example after a restore to a new phone). */
    fun decrypt(stored: String): String? = runCatching {
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }.getOrNull()
}

/** Capability names as the server sends them (core/access.py). */
object Cap {
    const val VIEW = "view"
    const val STAFF_MANAGE = "staff.manage"
    const val CATALOG_MANAGE = "catalog.manage"
    const val CRM = "crm"
    const val ORDERS_VIEW = "orders.view"
    const val ORDERS_DECIDE = "orders.decide"
    const val PURCHASING = "purchasing"
    const val STOCK = "stock"
    const val PRODUCTION_VIEW = "production.view"
    const val PRODUCTION_MANAGE = "production.manage"
    const val SALES_VIEW = "sales.view"
    const val SALES_MANAGE = "sales.manage"
    const val FINANCE_VIEW = "finance.view"
    const val FINANCE_MANAGE = "finance.manage"
    const val DASHBOARD_SALES = "dashboard.sales"
    const val DASHBOARD_FINANCE = "dashboard.finance"
    const val SHEETS = "sheets"
    const val IMPORTS_POST = "imports.post"
    const val EXPORT = "export"
    const val CHAT_INTERNAL = "chat.internal"
    const val SAFETY_VIEW = "safety.view"
    const val SAFETY_INSPECT = "safety.inspect"
    const val SAFETY_REPORT = "safety.report"
    const val SAFETY_ASSIGN = "safety.assign"
    const val SAFETY_VERIFY = "safety.verify"
    const val AUDIT_VIEW = "audit.view"
}

data class Biz(val id: Int, val name: String, val code: String, val roles: List<String>, val caps: Set<String>) {
    val label: String get() = "$code · $name"
}

/** The signed-in person: who they are and what they may do in each business. */
data class Me(
    val id: Int,
    val username: String,
    val name: String,
    val isMainBoss: Boolean,
    val isCustomer: Boolean,
    val mustChangePassword: Boolean,
    val companyName: String,
    val currency: String,
    val timezone: String,
    val buyerId: Int?,
    val buyerName: String,
    val businesses: List<Biz>,
    val raw: JsonObject,
) {
    fun can(cap: String, businessId: Int? = null): Boolean =
        if (businessId == null) businesses.any { cap in it.caps } else biz(businessId)?.caps?.contains(cap) == true

    fun canAny(vararg caps: String): Boolean = caps.any { can(it) }

    fun with(cap: String): List<Biz> = businesses.filter { cap in it.caps }

    fun biz(id: Int?): Biz? = businesses.firstOrNull { it.id == id }

    val roles: Set<String> get() = businesses.flatMap { it.roles }.toSet()

    val roleLabel: String
        get() = when {
            isMainBoss -> "Main Boss"
            isCustomer -> "Customer"
            else -> roles.map(::roleName).distinct().joinToString(", ").ifEmpty { "No role yet" }
        }

    companion object {
        fun roleName(role: String) = when (role) {
            "MAIN_BOSS" -> "Main Boss"
            "HOLDER" -> "Business Holder"
            "SELLER" -> "Seller"
            "OPERATIONS" -> "Operations Staff"
            "CUSTOMER" -> "Customer"
            else -> role
        }

        fun from(o: JsonObject): Me {
            val company = o.objOrNull("company")
            return Me(
                id = o.int("id"),
                username = o.str("username"),
                name = o.str("name").ifEmpty { o.str("username") },
                isMainBoss = o.bool("is_main_boss"),
                isCustomer = o.bool("is_customer"),
                mustChangePassword = o.bool("must_change_password"),
                companyName = company?.str("name").orEmpty(),
                currency = company?.str("currency")?.ifEmpty { null } ?: "BDT",
                timezone = company?.str("timezone")?.ifEmpty { null } ?: "Asia/Dhaka",
                buyerId = o.objOrNull("buyer")?.int("id"),
                buyerName = o.objOrNull("buyer")?.str("name").orEmpty(),
                businesses = o.objs("businesses").map {
                    Biz(it.int("id"), it.str("name"), it.str("code"), it.strings("roles"), it.strings("capabilities").toSet())
                },
                raw = o,
            )
        }
    }
}

// ========================================================================
// SIGN-IN SESSION & ROLES END
// ========================================================================
