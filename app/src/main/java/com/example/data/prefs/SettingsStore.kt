package com.example.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.db.CustomerAccountEntity
import com.example.data.db.CustomerTaxProfile
import com.example.domain.MarkupTier
import com.example.domain.PricingEngine
import com.example.domain.PricingMode
import com.example.domain.RoundingStrategy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.nmeDataStore by preferencesDataStore(name = "nme_shop_settings")

data class ShopSettings(
    val businessName: String = "North Main Equipment",
    val businessPhone: String = "(530) 555-0199 (Demo)",
    val businessEmail: String = "shop@northmain-demo.example",
    val businessAddress: String = "100 North Main St, Red Bluff, CA (Demo)",
    val invoiceFooterNote: String = "Thank you for choosing North Main Equipment. All parts & labor warranties per shop policy.",
    val pricingMode: PricingMode = PricingMode.TIERED_MARKUP,
    val defaultTargetMarginBps: Int = 4000, // 40.0% fallback if switched to Target Margin mode
    val roundingStrategy: RoundingStrategy = RoundingStrategy.EXACT_CENTS,
    val markupTiers: List<MarkupTier> = PricingEngine.defaultExampleTiers(),
    val defaultSalesTaxBps: Int = 850, // 8.50% Tehama County, CA standard rate
    val defaultAgTaxBps: Int = 350, // 3.50% CA CDTFA 5.0% farm equipment partial exemption off 8.50%
    val taxPartsByDefault: Boolean = true,
    val taxLaborByDefault: Boolean = false,
    val taxFeesByDefault: Boolean = true,
    val nextJobSequence: Int = 1005,
    val nextInvoiceSequence: Int = 2005,
    val isDemoMode: Boolean = true,
    val demoSeededOnce: Boolean = false,
    val demoConfigVersion: Int = 2,
    val darkThemeEnabled: Boolean = false
) {
    fun resolveTaxRateBps(profile: CustomerTaxProfile, customTaxRateBps: Int? = null): Int = when (profile) {
        CustomerTaxProfile.STANDARD -> defaultSalesTaxBps
        CustomerTaxProfile.AGRICULTURAL -> defaultAgTaxBps
        CustomerTaxProfile.TAX_EXEMPT -> 0
        CustomerTaxProfile.CUSTOM -> (customTaxRateBps ?: defaultSalesTaxBps).coerceIn(0, 5000)
    }

    fun resolveTaxProfileLabel(profile: CustomerTaxProfile): String = when (profile) {
        CustomerTaxProfile.STANDARD -> "Tehama Standard"
        CustomerTaxProfile.AGRICULTURAL -> "Ag Partial Exempt"
        CustomerTaxProfile.TAX_EXEMPT -> "Tax-Exempt / Resale"
        CustomerTaxProfile.CUSTOM -> "Custom Tax Rate"
    }

    fun resolveAccountTaxRateBps(account: CustomerAccountEntity): Int {
        val profile = runCatching { CustomerTaxProfile.valueOf(account.taxProfile) }
            .getOrDefault(CustomerTaxProfile.STANDARD)
        return resolveTaxRateBps(profile, account.customTaxRateBps)
    }
}

class SettingsStore(private val context: Context) {

    private object Keys {
        val BUSINESS_NAME = stringPreferencesKey("business_name")
        val BUSINESS_PHONE = stringPreferencesKey("business_phone")
        val BUSINESS_EMAIL = stringPreferencesKey("business_email")
        val BUSINESS_ADDRESS = stringPreferencesKey("business_address")
        val INVOICE_FOOTER = stringPreferencesKey("invoice_footer")
        val PRICING_MODE = stringPreferencesKey("pricing_mode")
        val DEFAULT_TARGET_MARGIN_BPS = intPreferencesKey("default_target_margin_bps")
        val ROUNDING_STRATEGY = stringPreferencesKey("rounding_strategy")
        val MARKUP_TIERS_JSON = stringPreferencesKey("markup_tiers_json")
        val DEFAULT_SALES_TAX_BPS = intPreferencesKey("default_sales_tax_bps")
        val DEFAULT_AG_TAX_BPS = intPreferencesKey("default_ag_tax_bps")
        val TAX_PARTS = booleanPreferencesKey("tax_parts")
        val TAX_LABOR = booleanPreferencesKey("tax_labor")
        val TAX_FEES = booleanPreferencesKey("tax_fees")
        val NEXT_JOB_SEQ = intPreferencesKey("next_job_seq")
        val NEXT_INV_SEQ = intPreferencesKey("next_inv_seq")
        val IS_DEMO_MODE = booleanPreferencesKey("is_demo_mode")
        val DEMO_SEEDED_ONCE = booleanPreferencesKey("demo_seeded_once")
        val DEMO_CONFIG_VERSION = intPreferencesKey("demo_config_version")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val settingsFlow: Flow<ShopSettings> = context.nmeDataStore.data.map { prefs ->
        val tiersJson = prefs[Keys.MARKUP_TIERS_JSON]
        val tiers = if (tiersJson.isNullOrBlank()) {
            PricingEngine.defaultExampleTiers()
        } else {
            deserializeTiers(tiersJson)
        }
        ShopSettings(
            businessName = prefs[Keys.BUSINESS_NAME] ?: "North Main Equipment",
            businessPhone = prefs[Keys.BUSINESS_PHONE] ?: "(530) 555-0199 (Demo)",
            businessEmail = prefs[Keys.BUSINESS_EMAIL] ?: "shop@northmain-demo.example",
            businessAddress = prefs[Keys.BUSINESS_ADDRESS] ?: "100 North Main St, Red Bluff, CA (Demo)",
            invoiceFooterNote = prefs[Keys.INVOICE_FOOTER]
                ?: "Thank you for choosing North Main Equipment. All parts & labor warranties per shop policy.",
            pricingMode = prefs[Keys.PRICING_MODE]?.let {
                runCatching { PricingMode.valueOf(it) }.getOrNull()
            } ?: PricingMode.TIERED_MARKUP,
            defaultTargetMarginBps = prefs[Keys.DEFAULT_TARGET_MARGIN_BPS] ?: 4000,
            roundingStrategy = prefs[Keys.ROUNDING_STRATEGY]?.let {
                runCatching { RoundingStrategy.valueOf(it) }.getOrNull()
            } ?: RoundingStrategy.EXACT_CENTS,
            markupTiers = PricingEngine.recomputeTierFloors(tiers),
            defaultSalesTaxBps = prefs[Keys.DEFAULT_SALES_TAX_BPS] ?: 850,
            defaultAgTaxBps = prefs[Keys.DEFAULT_AG_TAX_BPS] ?: 350,
            taxPartsByDefault = prefs[Keys.TAX_PARTS] ?: true,
            taxLaborByDefault = prefs[Keys.TAX_LABOR] ?: false,
            taxFeesByDefault = prefs[Keys.TAX_FEES] ?: true,
            nextJobSequence = prefs[Keys.NEXT_JOB_SEQ] ?: 1005,
            nextInvoiceSequence = prefs[Keys.NEXT_INV_SEQ] ?: 2005,
            isDemoMode = prefs[Keys.IS_DEMO_MODE] ?: true,
            demoSeededOnce = prefs[Keys.DEMO_SEEDED_ONCE] ?: false,
            demoConfigVersion = prefs[Keys.DEMO_CONFIG_VERSION] ?: 1,
            darkThemeEnabled = prefs[Keys.DARK_THEME] ?: false
        )
    }

    suspend fun currentSettings(): ShopSettings = settingsFlow.first()

    suspend fun saveSettings(settings: ShopSettings) {
        val normalizedTiers = PricingEngine.recomputeTierFloors(settings.markupTiers)
        context.nmeDataStore.edit { prefs ->
            prefs[Keys.BUSINESS_NAME] = settings.businessName
            prefs[Keys.BUSINESS_PHONE] = settings.businessPhone
            prefs[Keys.BUSINESS_EMAIL] = settings.businessEmail
            prefs[Keys.BUSINESS_ADDRESS] = settings.businessAddress
            prefs[Keys.INVOICE_FOOTER] = settings.invoiceFooterNote
            prefs[Keys.PRICING_MODE] = settings.pricingMode.name
            prefs[Keys.DEFAULT_TARGET_MARGIN_BPS] = settings.defaultTargetMarginBps.coerceIn(0, 9999)
            prefs[Keys.ROUNDING_STRATEGY] = settings.roundingStrategy.name
            prefs[Keys.MARKUP_TIERS_JSON] = serializeTiers(normalizedTiers)
            prefs[Keys.DEFAULT_SALES_TAX_BPS] = settings.defaultSalesTaxBps.coerceIn(0, 5000)
            prefs[Keys.DEFAULT_AG_TAX_BPS] = settings.defaultAgTaxBps.coerceIn(0, 5000)
            prefs[Keys.TAX_PARTS] = settings.taxPartsByDefault
            prefs[Keys.TAX_LABOR] = settings.taxLaborByDefault
            prefs[Keys.TAX_FEES] = settings.taxFeesByDefault
            prefs[Keys.NEXT_JOB_SEQ] = settings.nextJobSequence
            prefs[Keys.NEXT_INV_SEQ] = settings.nextInvoiceSequence
            prefs[Keys.IS_DEMO_MODE] = settings.isDemoMode
            prefs[Keys.DEMO_SEEDED_ONCE] = settings.demoSeededOnce
            prefs[Keys.DEMO_CONFIG_VERSION] = settings.demoConfigVersion
            prefs[Keys.DARK_THEME] = settings.darkThemeEnabled
        }
    }

    suspend fun allocateNextJobAndInvoiceNumbers(): Pair<String, String> {
        var jobNum = ""
        var invNum = ""
        context.nmeDataStore.edit { prefs ->
            val jSeq = prefs[Keys.NEXT_JOB_SEQ] ?: 1005
            val iSeq = prefs[Keys.NEXT_INV_SEQ] ?: 2005
            jobNum = "JOB-$jSeq"
            invNum = "INV-$iSeq"
            prefs[Keys.NEXT_JOB_SEQ] = jSeq + 1
            prefs[Keys.NEXT_INV_SEQ] = iSeq + 1
        }
        return jobNum to invNum
    }

    companion object {
        const val CURRENT_DEMO_CONFIG_VERSION = 2

        fun serializeTiers(tiers: List<MarkupTier>): String {
            val arr = JSONArray()
            for (t in tiers) {
                val obj = JSONObject()
                obj.put("id", t.id)
                obj.put("minCostCents", t.minCostCents)
                if (t.maxCostCents == null) obj.put("maxCostCents", JSONObject.NULL)
                else obj.put("maxCostCents", t.maxCostCents)
                obj.put("markupBps", t.markupBps)
                arr.put(obj)
            }
            return arr.toString()
        }

        fun deserializeTiers(json: String): List<MarkupTier> {
            return try {
                val arr = JSONArray(json)
                val list = mutableListOf<MarkupTier>()
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val maxCost = if (obj.isNull("maxCostCents")) null else obj.getLong("maxCostCents")
                    list.add(
                        MarkupTier(
                            id = obj.optInt("id", i + 1),
                            minCostCents = obj.getLong("minCostCents"),
                            maxCostCents = maxCost,
                            markupBps = obj.getInt("markupBps")
                        )
                    )
                }
                if (list.isEmpty()) PricingEngine.defaultExampleTiers()
                else PricingEngine.recomputeTierFloors(list)
            } catch (_: Exception) {
                PricingEngine.defaultExampleTiers()
            }
        }
    }
}
