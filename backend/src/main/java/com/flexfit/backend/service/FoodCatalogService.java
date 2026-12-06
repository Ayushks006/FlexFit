package com.flexfit.backend.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class FoodCatalogService {

    private static final String CATALOG_RESOURCE = "data/food_nutrition_catalog.json";

    private final List<CatalogEntry> entries;

    public FoodCatalogService(ObjectMapper objectMapper) {
        this.entries = loadCatalog(objectMapper);
    }

    private List<CatalogEntry> loadCatalog(ObjectMapper objectMapper) {
        ClassPathResource resource = new ClassPathResource(CATALOG_RESOURCE);
        try (InputStream is = resource.getInputStream()) {
            CatalogFile file = objectMapper.readValue(is, CatalogFile.class);
            return file != null && file.foods() != null ? List.copyOf(file.foods()) : List.of();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load local nutrition catalog: " + CATALOG_RESOURCE, ex);
        }
    }

    public int size() {
        return entries.size();
    }

    public Optional<CatalogEntry> findById(String foodId) {
        if (foodId == null || foodId.isBlank()) {
            return Optional.empty();
        }
        String norm = foodId.trim().toLowerCase(Locale.ROOT);
        return entries.stream()
                .filter(e -> e.id().equalsIgnoreCase(norm))
                .findFirst();
    }

    public Optional<CatalogEntry> findBestMatch(String rawLabel) {
        String norm = normalizeLabel(rawLabel);
        if (norm.isEmpty()) {
            return Optional.empty();
        }

        // 1. Exact ID / displayName / alias match
        for (CatalogEntry entry : entries) {
            String idNorm = normalizeLabel(entry.id());
            String nameNorm = normalizeLabel(entry.displayName());
            if (norm.equals(idNorm) || norm.equals(nameNorm)) {
                return Optional.of(entry);
            }
            if (entry.aliases() != null) {
                for (String alias : entry.aliases()) {
                    if (norm.equals(normalizeLabel(alias))) {
                        return Optional.of(entry);
                    }
                }
            }
        }

        // 2. Strong normalized token overlap (require >= 1 meaningful token >= 4 chars or multi-token match;
        //    never silently map unrelated foods)
        Set<String> queryTokens = tokenize(norm);
        if (queryTokens.isEmpty()) {
            return Optional.empty();
        }

        CatalogEntry best = null;
        int bestScore = 0;

        for (CatalogEntry entry : entries) {
            int score = computeTokenMatchScore(queryTokens, entry);
            if (score > bestScore) {
                bestScore = score;
                best = entry;
            }
        }

        return bestScore >= 60 ? Optional.ofNullable(best) : Optional.empty();
    }

    public List<CatalogEntry> search(String query, int limit) {
        String norm = normalizeLabel(query);
        if (norm.isEmpty()) {
            return List.of();
        }

        record Scored(int score, CatalogEntry entry) {}
        List<Scored> matches = new ArrayList<>();

        for (CatalogEntry entry : entries) {
            String idNorm = normalizeLabel(entry.id());
            String nameNorm = normalizeLabel(entry.displayName());
            int score = 0;

            if (norm.equals(idNorm) || norm.equals(nameNorm)
                    || (entry.aliases() != null && entry.aliases().stream().anyMatch(a -> normalizeLabel(a).equals(norm)))) {
                score = 100;
            } else if (nameNorm.startsWith(norm)
                    || (entry.aliases() != null && entry.aliases().stream().anyMatch(a -> normalizeLabel(a).startsWith(norm)))) {
                score = 80;
            } else if (nameNorm.contains(norm)
                    || (entry.aliases() != null && entry.aliases().stream().anyMatch(a -> normalizeLabel(a).contains(norm)))) {
                score = 60;
            }

            if (score > 0) {
                matches.add(new Scored(score, entry));
            }
        }

        return matches.stream()
                .sorted(Comparator.comparingInt(Scored::score).reversed()
                        .thenComparing(s -> s.entry().displayName()))
                .limit(Math.max(1, limit))
                .map(Scored::entry)
                .toList();
    }

    public ServingNutrition calculateStandardServing(CatalogEntry entry) {
        return calculateServing(entry, 1.0);
    }

    public ServingNutrition calculateServing(CatalogEntry entry, double multiplier) {
        double safeMult = Math.max(0.25, Math.min(10.0, multiplier));
        double totalGrams = entry.servingWeightG() * safeMult;
        BigDecimal grams = BigDecimal.valueOf(totalGrams).setScale(1, RoundingMode.HALF_UP);
        BigDecimal factor = BigDecimal.valueOf(totalGrams / 100.0);

        int calories = (int) Math.round(entry.caloriesPer100g() * (totalGrams / 100.0));
        BigDecimal protein = BigDecimal.valueOf(entry.proteinPer100g()).multiply(factor).setScale(2, RoundingMode.HALF_UP);
        BigDecimal carbs = BigDecimal.valueOf(entry.carbsPer100g()).multiply(factor).setScale(2, RoundingMode.HALF_UP);
        BigDecimal fats = BigDecimal.valueOf(entry.fatsPer100g()).multiply(factor).setScale(2, RoundingMode.HALF_UP);

        return new ServingNutrition(
                entry.servingDescription() + " (" + Math.round(totalGrams) + "g)",
                grams,
                calories,
                protein,
                carbs,
                fats
        );
    }

    public static String normalizeLabel(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim()
                .toLowerCase(Locale.ROOT)
                .replace('_', ' ')
                .replace('-', ' ')
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private Set<String> tokenize(String norm) {
        return Arrays.stream(norm.split("\\s+"))
                .filter(t -> t.length() >= 3)
                .collect(Collectors.toSet());
    }

    private int computeTokenMatchScore(Set<String> queryTokens, CatalogEntry entry) {
        Set<String> nameTokens = tokenize(normalizeLabel(entry.displayName()));
        long nameOverlap = queryTokens.stream().filter(nameTokens::contains).count();
        if (nameOverlap > 0 && nameOverlap == queryTokens.size()) {
            return 90;
        }
        if (entry.aliases() != null) {
            for (String alias : entry.aliases()) {
                Set<String> aliasTokens = tokenize(normalizeLabel(alias));
                long aliasOverlap = queryTokens.stream().filter(aliasTokens::contains).count();
                if (aliasOverlap > 0 && aliasOverlap == queryTokens.size()) {
                    return 85;
                }
            }
        }
        if (nameOverlap >= 2) {
            return 65;
        }
        return 0;
    }

    public record ServingNutrition(
            String servingSizeLabel,
            BigDecimal servingWeightG,
            int calories,
            BigDecimal proteinG,
            BigDecimal carbsG,
            BigDecimal fatsG
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CatalogFile(
            @JsonProperty("catalog_version") String catalogVersion,
            @JsonProperty("foods") List<CatalogEntry> foods
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CatalogEntry(
            @JsonProperty("id") String id,
            @JsonProperty("display_name") String displayName,
            @JsonProperty("aliases") List<String> aliases,
            @JsonProperty("category") String category,
            @JsonProperty("serving_description") String servingDescription,
            @JsonProperty("serving_weight_g") double servingWeightG,
            @JsonProperty("calories_per_100g") double caloriesPer100g,
            @JsonProperty("protein_per_100g") double proteinPer100g,
            @JsonProperty("carbs_per_100g") double carbsPer100g,
            @JsonProperty("fats_per_100g") double fatsPer100g,
            @JsonProperty("data_source") String dataSource,
            @JsonProperty("is_estimated") boolean isEstimated
    ) {}
}
