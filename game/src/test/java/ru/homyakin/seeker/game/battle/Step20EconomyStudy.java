package ru.homyakin.seeker.game.battle;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import ru.homyakin.seeker.game.item.models.ItemRarity;
import ru.homyakin.seeker.game.item.storm.StormEnhanceConfig;
import ru.homyakin.seeker.game.personage.models.PersonageSlot;
import ru.homyakin.seeker.game.shop.ShopConfig;
import ru.homyakin.seeker.game.shop.models.ShopItemType;

/** Read-only economics at repository prices; no Spring context, database or random draws. */
public final class Step20EconomyStudy {
    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final String STORM_PREFIX = "homyakin.seeker.item.storm-enhance.";
    private static final String SHOP_PREFIX = "homyakin.seeker.shop.";
    static final List<Integer> TARGETS = List.of(3, 6, 8, 10, 20);

    private Step20EconomyStudy() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected a new report JSON path");
        }
        final var properties = properties();
        final var storm = storm(properties);
        final var shop = shop(properties);
        final var report = new LinkedHashMap<String, Object>();
        report.put("purpose", "STEP_20_UNCHANGED_PRICES_NOT_LIVE_ECONOMY_OR_CALENDAR_FORECAST");
        final var selected = new TreeMap<String, String>();
        properties.stringPropertyNames().stream()
            .filter(key -> key.startsWith(STORM_PREFIX) || key.startsWith(SHOP_PREFIX)
                || key.startsWith("homyakin.seeker.event.anomaly.reward."))
            .forEach(key -> selected.put(key, properties.getProperty(key)));
        report.put("repositoryProperties", selected);
        report.put("stormObservableFingerprint", Step123ReferenceEconomy.configured().fingerprint());
        report.put("maxPriceSupportedStateLevel", storm.maxPriceSupportedStateLevel());
        final var priceDomain = new ArrayList<Map<String, Object>>();
        for (int level = 0; level < storm.maxPriceSupportedStateLevel(); level++) {
            final var costs = new TreeMap<String, Integer>();
            for (final var entry : slotGroups().entrySet()) {
                costs.put(entry.getKey(), storm.costForLevel(level, entry.getValue()).value());
            }
            priceDomain.add(Map.of("currentLevel", level, "probabilities", storm.probabilitiesForLevel(level),
                "costs", costs));
        }
        report.put("priceDomain", priceDomain);
        final var expectations = new TreeMap<String, List<Expectation>>();
        for (final var entry : slotGroups().entrySet()) {
            expectations.put(entry.getKey(), TARGETS.stream()
                .map(target -> expected(storm, entry.getValue(), target)).toList());
        }
        report.put("firstPassageExpectationsFromZero", expectations);
        final var sets = new ArrayList<Map<String, Object>>();
        for (final int target : TARGETS) {
            var sevenItems = BigDecimal.ZERO;
            for (final var slot : PersonageSlot.values()) {
                sevenItems = sevenItems.add(expected(storm, Set.of(slot), target).stormShards(), PRECISION);
            }
            var sixItems = expected(storm, Set.of(PersonageSlot.MAIN_HAND, PersonageSlot.OFF_HAND), target)
                .stormShards();
            for (final var slot : PersonageSlot.values()) {
                if (slot != PersonageSlot.MAIN_HAND && slot != PersonageSlot.OFF_HAND) {
                    sixItems = sixItems.add(expected(storm, Set.of(slot), target).stormShards(), PRECISION);
                }
            }
            sets.add(Map.of("target", target, "sevenIndependentItemsShards", sevenItems,
                "sixIndependentItemsWithTwoHandedShards", sixItems));
        }
        report.put("wholeSetExpectationsNotSyntheticAllSlotItem", sets);
        final var buyingPrices = new LinkedHashMap<String, Integer>();
        final var sellingPrices = new LinkedHashMap<String, Integer>();
        final var upgradePrices = new LinkedHashMap<String, Integer>();
        for (final var rarity : ItemRarity.values()) {
            final int buy = shop.buyingPriceByRarity(rarity).value();
            buyingPrices.put(rarity.name(), buy);
            sellingPrices.put(rarity.name(), buy / Integer.parseInt(properties.getProperty(SHOP_PREFIX
                + "sellDiscountDivider")));
            rarity.next().ifPresent(next -> upgradePrices.put(rarity.name(),
                (int) (shop.buyingPriceByRarity(next).value() * 1.5)));
        }
        buyingPrices.put("RANDOM", shop.buyingPriceByType(ShopItemType.RANDOM).value());
        report.put("buyingPrices", buyingPrices);
        report.put("sellingPricesByConfiguredDivider", sellingPrices);
        report.put("upgradePricesByCurrentServiceFormula", upgradePrices);
        report.put("specificObjectPrices", Map.of("oneSlot", shop.specificObjectBuyPrice(1).value(),
            "twoSlots", shop.specificObjectBuyPrice(2).value()));
        report.put("limits", List.of("Expectations, not a guaranteed budget, percentile or calendar time",
            "Every paid attempt is rounded before the first-passage recurrence",
            "Whole sets are sums over real independently enhanced items",
            "No new prices, desired duration, economic cap or live population distribution chosen"));
        Files.writeString(Path.of(args[0]), PveAdaptationStudy.JSON.writerWithDefaultPrettyPrinter()
            .writeValueAsString(report) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        System.out.println("complete unchanged-price report=" + args[0]);
    }

    /** First-passage increments include ordinary self-transitions and one-level rollbacks. */
    static Expectation expected(StormEnhanceConfig storm, Set<PersonageSlot> slots, int target) {
        if (target < 0 || target > storm.maxPriceSupportedStateLevel()) {
            throw new IllegalArgumentException("Target outside the represented price domain");
        }
        var attemptsStep = BigDecimal.ZERO;
        var costStep = BigDecimal.ZERO;
        var attempts = BigDecimal.ZERO;
        var shards = BigDecimal.ZERO;
        for (int level = 0; level < target; level++) {
            final var chances = storm.probabilitiesForLevel(level);
            final var rollback = BigDecimal.valueOf(chances.rollbackPercent());
            final var success = BigDecimal.valueOf(chances.successPercent());
            attemptsStep = HUNDRED.add(rollback.multiply(attemptsStep, PRECISION), PRECISION)
                .divide(success, PRECISION);
            costStep = HUNDRED.multiply(BigDecimal.valueOf(storm.costForLevel(level, slots).value()))
                .add(rollback.multiply(costStep, PRECISION), PRECISION).divide(success, PRECISION);
            attempts = attempts.add(attemptsStep, PRECISION);
            shards = shards.add(costStep, PRECISION);
        }
        return new Expectation(target, attempts, shards);
    }

    static Map<String, Set<PersonageSlot>> slotGroups() {
        final var result = new TreeMap<String, Set<PersonageSlot>>();
        for (final var slot : PersonageSlot.values()) {
            result.put(slot.name(), Set.of(slot));
        }
        result.put("TWO_HANDED", Set.of(PersonageSlot.MAIN_HAND, PersonageSlot.OFF_HAND));
        result.put("SYNTHETIC_ALL_SLOTS_FOR_NUMERIC_GUARD_ONLY", EnumSet.allOf(PersonageSlot.class));
        return result;
    }

    static Properties properties() throws IOException {
        final var result = new Properties();
        try (final var input = Step20EconomyStudy.class.getResourceAsStream("/application.properties")) {
            if (input == null) {
                throw new IOException("Repository application.properties missing");
            }
            result.load(input);
        }
        return result;
    }

    static StormEnhanceConfig storm(Properties properties) {
        final var result = new StormEnhanceConfig();
        result.setBaseCost(integer(properties, STORM_PREFIX + "base-cost"));
        result.setCostMultiplierNumerator(integer(properties, STORM_PREFIX + "cost-multiplier-numerator"));
        result.setCostMultiplierDenominator(integer(properties, STORM_PREFIX + "cost-multiplier-denominator"));
        result.setBaseSuccessPercent(integer(properties, STORM_PREFIX + "base-success-percent"));
        result.setSuccessMultiplier(decimal(properties, STORM_PREFIX + "success-multiplier"));
        result.setFailurePeakLevel(integer(properties, STORM_PREFIX + "failure-peak-level"));
        result.setFailureBaseWeight(decimal(properties, STORM_PREFIX + "failure-base-weight"));
        result.setFailureGrowMultiplier(decimal(properties, STORM_PREFIX + "failure-grow-multiplier"));
        result.setFailureDecayMultiplier(decimal(properties, STORM_PREFIX + "failure-decay-multiplier"));
        result.setRollbackFromLevel(integer(properties, STORM_PREFIX + "rollback-from-level"));
        result.setRollbackBaseWeight(decimal(properties, STORM_PREFIX + "rollback-base-weight"));
        result.setRollbackGrowMultiplier(decimal(properties, STORM_PREFIX + "rollback-grow-multiplier"));
        return result;
    }

    static ShopConfig shop(Properties properties) {
        final var result = new ShopConfig();
        result.setSellDiscountDivider(integer(properties, SHOP_PREFIX + "sellDiscountDivider"));
        result.setCommonPrice(integer(properties, SHOP_PREFIX + "commonPrice"));
        result.setUncommonPrice(integer(properties, SHOP_PREFIX + "uncommonPrice"));
        result.setRarePrice(integer(properties, SHOP_PREFIX + "rarePrice"));
        result.setEpicPrice(integer(properties, SHOP_PREFIX + "epicPrice"));
        result.setLegendaryPrice(integer(properties, SHOP_PREFIX + "legendaryPrice"));
        result.setRandomPrice(integer(properties, SHOP_PREFIX + "randomPrice"));
        return result;
    }

    private static int integer(Properties properties, String key) {
        return Integer.parseInt(properties.getProperty(key));
    }

    private static double decimal(Properties properties, String key) {
        return Double.parseDouble(properties.getProperty(key));
    }

    record Expectation(int target, BigDecimal attempts, BigDecimal stormShards) { }
}
