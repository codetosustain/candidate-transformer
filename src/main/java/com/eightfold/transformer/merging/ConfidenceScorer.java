package com.eightfold.transformer.merging;

import com.eightfold.transformer.model.CanonicalProfile;
import com.eightfold.transformer.model.RawRecord;

import java.util.List;

/**
 * Assigns confidence scores based on source agreement and source reliability.
 *
 * POLICY: a field confirmed by multiple independent sources scores higher than
 * one seen in only a single source. Structured sources are weighted slightly
 * higher per-mention than unstructured ones, since they're typically curated
 * rather than scraped/parsed. This is a simple, explainable heuristic — not a
 * statistically rigorous model — and that tradeoff is intentional given the
 * brief's emphasis on explainability over sophistication.
 */
public class ConfidenceScorer {

    private static final double STRUCTURED_WEIGHT = 0.5;
    private static final double UNSTRUCTURED_WEIGHT = 0.35;
    private static final double MULTI_SOURCE_BONUS = 0.15;

    private static final List<String> STRUCTURED_SOURCES = List.of("csv", "ats_json");

    /**
     * Confidence for a single skill, based on how many of the group's sources
     * independently mentioned it.
     */
    public double scoreSkill(int sourceCount, int totalSources) {
        if (sourceCount <= 0) return 0.0;
        double base = (double) sourceCount / totalSources;
        return Math.min(1.0, base + (sourceCount > 1 ? MULTI_SOURCE_BONUS : 0));
    }

    /**
     * Overall profile confidence — a weighted average reflecting how many
     * fields were populated, how many sources agreed, and source reliability.
     */
    public double scoreProfile(CanonicalProfile profile, List<RawRecord> group) {
        double score = 0.0;
        int factors = 0;

        // Source diversity: more independent sources = higher baseline confidence
        double sourceDiversityScore = sourceWeight(group);
        score += sourceDiversityScore;
        factors++;

        // Field completeness: how many of the core fields are actually populated
        double completeness = fieldCompleteness(profile);
        score += completeness;
        factors++;

        // Multi-source agreement bonus: did more than one source contribute data
        if (group.size() > 1) {
            score += MULTI_SOURCE_BONUS;
            factors++;
        }

        return Math.min(1.0, score / Math.max(1, factors) + (group.size() > 1 ? 0.0 : 0.0));
    }

    private double sourceWeight(List<RawRecord> group) {
        double total = 0.0;
        for (RawRecord r : group) {
            total += STRUCTURED_SOURCES.contains(r.sourceType) ? STRUCTURED_WEIGHT : UNSTRUCTURED_WEIGHT;
        }
        return Math.min(1.0, total);
    }

    private double fieldCompleteness(CanonicalProfile profile) {
        int populated = 0;
        int total = 8; // core fields we check

        if (profile.fullName != null) populated++;
        if (profile.emails != null && !profile.emails.isEmpty()) populated++;
        if (profile.phones != null && !profile.phones.isEmpty()) populated++;
        if (profile.headline != null) populated++;
        if (profile.skills != null && !profile.skills.isEmpty()) populated++;
        if (profile.experience != null && !profile.experience.isEmpty()) populated++;
        if (profile.education != null && !profile.education.isEmpty()) populated++;
        if (profile.yearsExperience != null) populated++;

        return (double) populated / total;
    }
}