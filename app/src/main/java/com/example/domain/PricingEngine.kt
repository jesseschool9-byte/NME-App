package com.example.domain

import java.math.BigDecimal
import java.math.RoundingMode

enum class PricingMode(val label: String) {
    TARGET_MARGIN("Target Gross Margin"),
    TIERED_MARKUP("Tiered Markup")
}

enum class RoundingStrategy(val label: String) {
    EXACT_CENTS("Exact Cents"),
    NEAREST_NICKEL("Nearest $0.05"),
    ENDING_99("Ending in .99")
}

/**
 * Editable wholesale cost tier for Ryan's automatic tiered markup mode.
 * minCostCents & maxCostCents are inclusive bounds; maxCostCents == null means "Over previous max".
 * markupBps is markup percentage in basis points (e.g., 10000 = 100.00%, 4000 = 40.00%).
 */
data class MarkupTier(
    val id: Int,
    val minCostCents: Long,
    val maxCostCents: Long?,
    val markupBps: Int,
    val computedFloorPriceCents: Long = 0L
) {
    fun equivalentGrossMarginPercent(): BigDecimal {
        // Equivalent gross margin = markup / (1 + markup) * 100
        val markup = BigDecimal.valueOf(markupBps.toLong()).divide(BigDecimal.valueOf(10000), 8, RoundingMode.HALF_UP)
        val denom = BigDecimal.ONE.add(markup)
        if (denom.compareTo(BigDecimal.ZERO) <= 0) return BigDecimal.ZERO
        return markup.divide(denom, 6, RoundingMode.HALF_UP)
            .multiply(BigDecimal.valueOf(100))
            .setScale(1, RoundingMode.HALF_UP)
    }
}

data class PricingResult(
    val costCents: Long,
    val modeUsed: PricingMode,
    val unroundedRecommendedCents: Long,
    val recommendedPriceCents: Long,
    val actualSellingPriceCents: Long,
    val grossProfitCents: Long,
    val actualMarginPercent: BigDecimal?, // null when actualSellingPriceCents == 0 (display "N/A")
    val targetOrExpectedMarginPercent: BigDecimal,
    val effectiveRecommendedMarginPercent: BigDecimal?,
    val roundingMarginShortfallPercent: BigDecimal?, // positive if rounding lowered margin below target
    val appliedMarkupBps: Int?,
    val floorApplied: Boolean,
    val isBelowCost: Boolean,
    val isBelowTargetMargin: Boolean,
    val validationError: String? = null
)

object PricingEngine {

    private val HUNDRED = BigDecimal.valueOf(100)
    private val TEN_THOUSAND = BigDecimal.valueOf(10000)

    /**
     * Proposed editable example tiers from the NME brief (not approved rates).
     */
    fun defaultExampleTiers(): List<MarkupTier> = recomputeTierFloors(
        listOf(
            MarkupTier(1, 1L, 500L, 10000),       // $0.01 - $5.00 -> 100%
            MarkupTier(2, 501L, 1500L, 8000),     // $5.01 - $15.00 -> 80%
            MarkupTier(3, 1501L, 5000L, 6000),    // $15.01 - $50.00 -> 60%
            MarkupTier(4, 5001L, 10000L, 5000),   // $50.01 - $100.00 -> 50%
            MarkupTier(5, 10001L, 25000L, 4000),  // $100.01 - $250.00 -> 40%
            MarkupTier(6, 25001L, 50000L, 3000),  // $250.01 - $500.00 -> 30%
            MarkupTier(7, 50001L, 100000L, 2500), // $500.01 - $1,000.00 -> 25%
            MarkupTier(8, 100001L, null, 2000)    // Over $1,000.00 -> 20%
        )
    )

    /**
     * Recomputes monotonic retail floor across all tier boundaries so a slightly higher cost
     * never drops to a lower recommended price than the previous tier's upper boundary.
     */
    fun recomputeTierFloors(tiers: List<MarkupTier>): List<MarkupTier> {
        val sorted = tiers.sortedBy { it.minCostCents }
        var runningFloorCents = 0L
        return sorted.mapIndexed { index, tier ->
            val currentFloor = if (index == 0) 0L else runningFloorCents
            val updated = tier.copy(computedFloorPriceCents = currentFloor)
            if (tier.maxCostCents != null) {
                val boundaryRetail = calculateMarkupPriceCents(tier.maxCostCents, tier.markupBps)
                runningFloorCents = maxOf(currentFloor, boundaryRetail)
            }
            updated
        }
    }

    /**
     * Exact Target Gross Margin formula:
     * Recommended price = Cost / (1 - Target Margin / 100)
     */
    fun calculateTargetMarginPriceCents(costCents: Long, targetMarginBps: Int): Long {
        require(costCents >= 0L) { "Cost cannot be negative" }
        require(targetMarginBps in 0 until 10000) { "Target margin must be >= 0% and < 100%" }
        if (costCents == 0L) return 0L
        val costDollars = BigDecimal.valueOf(costCents).divide(HUNDRED, 6, RoundingMode.HALF_UP)
        val marginFraction = BigDecimal.valueOf(targetMarginBps.toLong()).divide(TEN_THOUSAND, 8, RoundingMode.HALF_UP)
        val denominator = BigDecimal.ONE.subtract(marginFraction)
        val priceDollars = costDollars.divide(denominator, 6, RoundingMode.HALF_UP)
        return priceDollars.multiply(HUNDRED).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }

    /**
     * Exact Markup formula:
     * Markup price = Cost * (1 + Markup % / 100)
     */
    fun calculateMarkupPriceCents(costCents: Long, markupBps: Int): Long {
        require(costCents >= 0L) { "Cost cannot be negative" }
        require(markupBps >= 0) { "Markup cannot be negative" }
        if (costCents == 0L) return 0L
        val costDollars = BigDecimal.valueOf(costCents).divide(HUNDRED, 6, RoundingMode.HALF_UP)
        val factor = BigDecimal.ONE.add(
            BigDecimal.valueOf(markupBps.toLong()).divide(TEN_THOUSAND, 8, RoundingMode.HALF_UP)
        )
        val priceDollars = costDollars.multiply(factor)
        return priceDollars.multiply(HUNDRED).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }

    fun applyRounding(cents: Long, strategy: RoundingStrategy): Long {
        if (cents <= 0L) return 0L
        return when (strategy) {
            RoundingStrategy.EXACT_CENTS -> cents
            RoundingStrategy.NEAREST_NICKEL -> {
                val remainder = cents % 5L
                if (remainder >= 3L) cents + (5L - remainder) else cents - remainder
            }
            RoundingStrategy.ENDING_99 -> {
                // Nearest price ending in .99 (minimum $0.99 for positive prices)
                val dollars = cents / 100L
                val remainder = cents % 100L
                val candidate = if (remainder >= 50L || dollars == 0L) {
                    dollars * 100L + 99L
                } else {
                    (dollars - 1L) * 100L + 99L
                }
                maxOf(99L, candidate)
            }
        }
    }

    fun calculateActualMarginPercent(costCents: Long, sellingPriceCents: Long): BigDecimal? {
        if (sellingPriceCents <= 0L) return null
        val profit = BigDecimal.valueOf(sellingPriceCents - costCents)
        val price = BigDecimal.valueOf(sellingPriceCents)
        return profit.divide(price, 6, RoundingMode.HALF_UP)
            .multiply(HUNDRED)
            .setScale(2, RoundingMode.HALF_UP)
    }

    /**
     * Full single-mode pricing evaluation. Never applies both target margin and markup together.
     */
    fun evaluate(
        costCents: Long,
        mode: PricingMode,
        targetMarginBps: Int,
        tiers: List<MarkupTier>,
        rounding: RoundingStrategy,
        actualSellingPriceOverrideCents: Long? = null
    ): PricingResult {
        if (costCents < 0L) {
            return PricingResult(
                costCents = 0L,
                modeUsed = mode,
                unroundedRecommendedCents = 0L,
                recommendedPriceCents = 0L,
                actualSellingPriceCents = 0L,
                grossProfitCents = 0L,
                actualMarginPercent = null,
                targetOrExpectedMarginPercent = BigDecimal.ZERO,
                effectiveRecommendedMarginPercent = null,
                roundingMarginShortfallPercent = null,
                appliedMarkupBps = null,
                floorApplied = false,
                isBelowCost = false,
                isBelowTargetMargin = false,
                validationError = "Purchase cost cannot be negative."
            )
        }
        if (mode == PricingMode.TARGET_MARGIN && (targetMarginBps < 0 || targetMarginBps >= 10000)) {
            return PricingResult(
                costCents = costCents,
                modeUsed = mode,
                unroundedRecommendedCents = 0L,
                recommendedPriceCents = 0L,
                actualSellingPriceCents = 0L,
                grossProfitCents = -costCents,
                actualMarginPercent = null,
                targetOrExpectedMarginPercent = BigDecimal.ZERO,
                effectiveRecommendedMarginPercent = null,
                roundingMarginShortfallPercent = null,
                appliedMarkupBps = null,
                floorApplied = false,
                isBelowCost = costCents > 0L,
                isBelowTargetMargin = true,
                validationError = "Target margin must be at least 0% and less than 100%."
            )
        }
        if (actualSellingPriceOverrideCents != null && actualSellingPriceOverrideCents < 0L) {
            return PricingResult(
                costCents = costCents,
                modeUsed = mode,
                unroundedRecommendedCents = 0L,
                recommendedPriceCents = 0L,
                actualSellingPriceCents = 0L,
                grossProfitCents = -costCents,
                actualMarginPercent = null,
                targetOrExpectedMarginPercent = BigDecimal.ZERO,
                effectiveRecommendedMarginPercent = null,
                roundingMarginShortfallPercent = null,
                appliedMarkupBps = null,
                floorApplied = false,
                isBelowCost = costCents > 0L,
                isBelowTargetMargin = true,
                validationError = "Selling price cannot be negative."
            )
        }

        val normalizedTiers = recomputeTierFloors(tiers.ifEmpty { defaultExampleTiers() })
        var appliedMarkupBps: Int? = null
        var floorApplied = false
        val targetMarginPct: BigDecimal

        val unroundedCents: Long = when (mode) {
            PricingMode.TARGET_MARGIN -> {
                targetMarginPct = BigDecimal.valueOf(targetMarginBps.toLong())
                    .divide(HUNDRED, 2, RoundingMode.HALF_UP)
                calculateTargetMarginPriceCents(costCents, targetMarginBps)
            }
            PricingMode.TIERED_MARKUP -> {
                if (costCents == 0L) {
                    val firstTier = normalizedTiers.first()
                    appliedMarkupBps = firstTier.markupBps
                    targetMarginPct = firstTier.equivalentGrossMarginPercent()
                    0L
                } else {
                    val matched = normalizedTiers.firstOrNull { tier ->
                        costCents >= tier.minCostCents &&
                            (tier.maxCostCents == null || costCents <= tier.maxCostCents)
                    } ?: normalizedTiers.last()
                    appliedMarkupBps = matched.markupBps
                    targetMarginPct = matched.equivalentGrossMarginPercent()
                    val rawMarkup = calculateMarkupPriceCents(costCents, matched.markupBps)
                    if (rawMarkup < matched.computedFloorPriceCents) {
                        floorApplied = true
                        matched.computedFloorPriceCents
                    } else {
                        rawMarkup
                    }
                }
            }
        }

        val recommendedCents = applyRounding(unroundedCents, rounding)
        val actualPriceCents = actualSellingPriceOverrideCents ?: recommendedCents
        val grossProfitCents = actualPriceCents - costCents
        val actualMargin = calculateActualMarginPercent(costCents, actualPriceCents)
        val effectiveRecMargin = calculateActualMarginPercent(costCents, recommendedCents)

        val roundingShortfall = if (effectiveRecMargin != null && effectiveRecMargin < targetMarginPct) {
            targetMarginPct.subtract(effectiveRecMargin).setScale(2, RoundingMode.HALF_UP)
        } else {
            BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        }

        val isBelowCost = actualPriceCents < costCents
        val isBelowTarget = when {
            costCents == 0L && actualPriceCents == 0L -> false
            actualMargin == null -> true
            else -> actualMargin < targetMarginPct
        }

        return PricingResult(
            costCents = costCents,
            modeUsed = mode,
            unroundedRecommendedCents = unroundedCents,
            recommendedPriceCents = recommendedCents,
            actualSellingPriceCents = actualPriceCents,
            grossProfitCents = grossProfitCents,
            actualMarginPercent = actualMargin,
            targetOrExpectedMarginPercent = targetMarginPct,
            effectiveRecommendedMarginPercent = effectiveRecMargin,
            roundingMarginShortfallPercent = roundingShortfall,
            appliedMarkupBps = appliedMarkupBps,
            floorApplied = floorApplied,
            isBelowCost = isBelowCost,
            isBelowTargetMargin = isBelowTarget,
            validationError = null
        )
    }

    /**
     * Weighted-average inventory cost when receiving new stock units.
     * Old invoice snapshots are never retroactively altered.
     */
    fun weightedAverageCostCents(
        existingQty: Int,
        existingUnitCostCents: Long,
        addedQty: Int,
        addedLandedUnitCostCents: Long
    ): Long {
        if (addedQty <= 0) return existingUnitCostCents
        val safeExistingQty = maxOf(0, existingQty)
        val totalQty = safeExistingQty + addedQty
        if (totalQty <= 0) return addedLandedUnitCostCents
        val totalValue = BigDecimal.valueOf(safeExistingQty.toLong())
            .multiply(BigDecimal.valueOf(existingUnitCostCents))
            .add(
                BigDecimal.valueOf(addedQty.toLong())
                    .multiply(BigDecimal.valueOf(addedLandedUnitCostCents))
            )
        return totalValue.divide(BigDecimal.valueOf(totalQty.toLong()), 0, RoundingMode.HALF_UP)
            .longValueExact()
    }
}
