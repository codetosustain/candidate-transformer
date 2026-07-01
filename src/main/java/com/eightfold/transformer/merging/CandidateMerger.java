package com.eightfold.transformer.merging;

import com.eightfold.transformer.model.CanonicalProfile;
import com.eightfold.transformer.model.RawRecord;
import com.eightfold.transformer.normalization.Normalizer;

import java.util.*;
import java.util.function.Predicate;

public class CandidateMerger {

    private static final List<String> STRUCTURED_SOURCES = List.of("csv", "ats_json");

    private final Normalizer normalizer;
    private final ConfidenceScorer confidenceScorer;

    public CandidateMerger(Normalizer normalizer) {
        this.normalizer = normalizer;
        this.confidenceScorer = new ConfidenceScorer();
    }

    public List<CanonicalProfile> mergeAll(List<RawRecord> allRecords) {
        List<CanonicalProfile> profiles = new ArrayList<>();
        if (allRecords == null || allRecords.isEmpty()) return profiles;

        List<List<RawRecord>> groups = groupByIdentity(allRecords);
        for (List<RawRecord> group : groups) {
            try {
                profiles.add(mergeGroup(group));
            } catch (Exception e) {
                System.err.println("Failed to merge group (size=" + group.size() +
                        "), skipping: " + e.getMessage());
            }
        }
        return profiles;
    }

    private List<List<RawRecord>> groupByIdentity(List<RawRecord> allRecords) {
        List<List<RawRecord>> groups = new ArrayList<>();
        for (RawRecord record : allRecords) {
            if (record == null) continue;
            boolean placed = false;
            for (List<RawRecord> group : groups) {
                if (belongsToGroup(record, group)) {
                    group.add(record);
                    placed = true;
                    break;
                }
            }
            if (!placed) {
                List<RawRecord> newGroup = new ArrayList<>();
                newGroup.add(record);
                groups.add(newGroup);
            }
        }
        return groups;
    }

    private boolean belongsToGroup(RawRecord record, List<RawRecord> group) {
        for (RawRecord existing : group) {
            if (hasEmail(record) && hasEmail(existing)) {
                String a = safeLower(firstEmail(record));
                String b = safeLower(firstEmail(existing));
                if (a != null && a.equals(b)) return true;
            }
            if (sameName(record, existing) && hasCorroboratingSignal(record, existing)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasEmail(RawRecord r) {
        return r != null && r.emails != null && !r.emails.isEmpty()
                && r.emails.get(0) != null && !r.emails.get(0).isBlank();
    }

    private String firstEmail(RawRecord r) {
        return hasEmail(r) ? r.emails.get(0) : null;
    }

    private String safeLower(String s) {
        return s == null ? null : s.trim().toLowerCase();
    }

    private boolean sameName(RawRecord a, RawRecord b) {
        if (a == null || b == null || a.fullName == null || b.fullName == null) return false;
        String an = a.fullName.trim();
        String bn = b.fullName.trim();
        return !an.isEmpty() && !bn.isEmpty() && an.equalsIgnoreCase(bn);
    }

    private boolean hasCorroboratingSignal(RawRecord a, RawRecord b) {
        if (a == null || b == null) return false;
        if (a.experience != null && b.experience != null) {
            for (var expA : a.experience) {
                if (expA == null) continue;
                String companyA = expA.get("company");
                if (companyA == null || companyA.isBlank()) continue;
                for (var expB : b.experience) {
                    if (expB == null) continue;
                    String companyB = expB.get("company");
                    if (companyB != null && companyA.trim().equalsIgnoreCase(companyB.trim())) return true;
                }
            }
        }
        if (a.location != null && b.location != null
                && !a.location.isBlank() && !b.location.isBlank()
                && a.location.trim().equalsIgnoreCase(b.location.trim())) {
            return true;
        }
        return false;
    }

    private CanonicalProfile mergeGroup(List<RawRecord> group) {
        CanonicalProfile profile = new CanonicalProfile();
        List<Map<String, String>> provenance = new ArrayList<>();

        List<RawRecord> safeGroup = group.stream().filter(Objects::nonNull).toList();
        if (safeGroup.isEmpty()) {
            profile.candidateId = "cand_" + UUID.randomUUID().toString().substring(0, 8);
            profile.emails = new ArrayList<>();
            profile.phones = new ArrayList<>();
            profile.links = new HashMap<>();
            profile.skills = new ArrayList<>();
            profile.experience = new ArrayList<>();
            profile.education = new ArrayList<>();
            profile.location = normalizer.normalizeLocation(null);
            profile.provenance = provenance;
            profile.overallConfidence = 0.0;
            return profile;
        }

        profile.candidateId = generateCandidateId(safeGroup);
        profile.emails = new ArrayList<>();
        profile.phones = new ArrayList<>();
        profile.links = new HashMap<>();
        profile.skills = new ArrayList<>();
        profile.experience = new ArrayList<>();
        profile.education = new ArrayList<>();

        // ---- full_name: structured wins ----
        RawRecord nameWinner = pickWinner(safeGroup, r -> r.fullName != null && !r.fullName.isBlank(), true);
        if (nameWinner != null) {
            profile.fullName = nameWinner.fullName.trim();
            provenance.add(provEntry("full_name", nameWinner.sourceType, "direct_field"));
        }

        // ---- headline: structured wins ----
        RawRecord headlineWinner = pickWinner(safeGroup, r -> r.headline != null && !r.headline.isBlank(), true);
        if (headlineWinner != null) {
            profile.headline = headlineWinner.headline.trim();
            provenance.add(provEntry("headline", headlineWinner.sourceType, "direct_field"));
        }

        // ---- emails: union, deduped, blank-filtered ----
        Set<String> emailSet = new LinkedHashSet<>();
        for (RawRecord r : safeGroup) {
            if (r.emails != null) {
                for (String e : r.emails) {
                    if (e != null && !e.isBlank()) emailSet.add(e.trim());
                }
            }
        }
        profile.emails = new ArrayList<>(emailSet);
        if (!profile.emails.isEmpty()) {
            provenance.add(provEntry("emails", safeGroup.get(0).sourceType, "union_dedup"));
        }

        // ---- phones: union, normalized to E.164 ----
        Set<String> phoneSet = new LinkedHashSet<>();
        for (RawRecord r : safeGroup) {
            if (r.phones != null) {
                for (String rawPhone : r.phones) {
                    if (rawPhone == null || rawPhone.isBlank()) continue;
                    String normalized = normalizer.normalizePhone(rawPhone, "IN");
                    if (normalized != null) phoneSet.add(normalized);
                }
            }
        }
        profile.phones = new ArrayList<>(phoneSet);
        if (!profile.phones.isEmpty()) {
            provenance.add(provEntry("phones", safeGroup.get(0).sourceType, "union_normalized_e164"));
        }

        // ---- location: prefer unstructured (richer), normalized ----
        RawRecord locationWinner = pickWinner(safeGroup, r -> r.location != null && !r.location.isBlank(), false);
        if (locationWinner != null) {
            profile.location = normalizer.normalizeLocation(locationWinner.location);
            provenance.add(provEntry("location", locationWinner.sourceType, "normalized_parse"));
        } else {
            profile.location = normalizer.normalizeLocation(null);
        }

        // ---- links: collected, blank-filtered ----
        for (RawRecord r : safeGroup) {
            if (r.githubUrl != null && !r.githubUrl.isBlank()) profile.links.put("github", r.githubUrl.trim());
            if (r.linkedinUrl != null && !r.linkedinUrl.isBlank()) profile.links.put("linkedin", r.linkedinUrl.trim());
        }
        if (!profile.links.isEmpty()) {
            provenance.add(provEntry("links", safeGroup.get(0).sourceType, "collected"));
        }

        // ---- skills: union across all sources, embedding-normalized ----
        List<String> allRawSkills = new ArrayList<>();
        for (RawRecord r : safeGroup) {
            if (r.skills != null) {
                for (String s : r.skills) {
                    if (s != null && !s.isBlank()) allRawSkills.add(s);
                }
            }
        }
        profile.skills = buildSkillEntries(allRawSkills, safeGroup);
        if (!profile.skills.isEmpty()) {
            provenance.add(provEntry("skills", safeGroup.get(0).sourceType, "union_embedding_normalized"));
        }

        // ---- experience: union, deduped by company+title, keeping richer entry ----
        Map<String, Map<String, String>> expDedup = new LinkedHashMap<>();
        for (RawRecord r : safeGroup) {
            if (r.experience == null) continue;
            for (var exp : r.experience) {
                if (exp == null) continue;
                String company = exp.get("company");
                String title = exp.get("title");
                if ((company == null || company.isBlank()) && (title == null || title.isBlank())) continue;

                String dedupKey = (company == null ? "" : company.trim().toLowerCase())
                        + "|"
                        + (title == null ? "" : title.trim().toLowerCase());

                Map<String, String> normalizedExp = new HashMap<>();
                normalizedExp.put("company", company);
                normalizedExp.put("title", title);
                normalizedExp.put("start", safeNormalizeDate(exp.get("start")));
                normalizedExp.put("end", safeNormalizeDate(exp.get("end")));
                normalizedExp.put("summary", exp.getOrDefault("summary", ""));

                if (!expDedup.containsKey(dedupKey)) {
                    expDedup.put(dedupKey, normalizedExp);
                } else {
                    // Keep richer entry: replace only if existing has no start date but new one does
                    Map<String, String> existing = expDedup.get(dedupKey);
                    if (existing.get("start") == null && normalizedExp.get("start") != null) {
                        expDedup.put(dedupKey, normalizedExp);
                    }
                }
            }
        }
        profile.experience = new ArrayList<>(expDedup.values());
        if (!profile.experience.isEmpty()) {
            provenance.add(provEntry("experience", safeGroup.get(0).sourceType, "union_normalized_dates_deduped"));
        }

        // ---- education: union, thin entries filtered ----
        for (RawRecord r : safeGroup) {
            if (r.education == null) continue;
            for (var edu : r.education) {
                if (edu == null) continue;
                String institution = edu.get("institution");
                if (institution == null || institution.isBlank()) continue;
                profile.education.add(edu);
            }
        }
        if (!profile.education.isEmpty()) {
            provenance.add(provEntry("education", safeGroup.get(0).sourceType, "union"));
        }

        // ---- years_experience: derived from earliest valid start date ----
        profile.yearsExperience = deriveYearsExperience(profile.experience);

        profile.provenance = provenance;
        profile.overallConfidence = confidenceScorer.scoreProfile(profile, safeGroup);

        return profile;
    }

    private String safeNormalizeDate(String rawDate) {
        try {
            return normalizer.normalizeDate(rawDate);
        } catch (Exception e) {
            System.err.println("Date normalization failed for '" + rawDate + "': " + e.getMessage());
            return null;
        }
    }

    private RawRecord pickWinner(List<RawRecord> group, Predicate<RawRecord> hasField, boolean preferStructured) {
        List<RawRecord> withField = group.stream().filter(hasField).toList();
        if (withField.isEmpty()) return null;
        for (RawRecord r : withField) {
            boolean isStructured = STRUCTURED_SOURCES.contains(r.sourceType);
            if (preferStructured == isStructured) return r;
        }
        return withField.get(0);
    }

    private List<Map<String, Object>> buildSkillEntries(List<String> rawSkills, List<RawRecord> group) {
        if (rawSkills.isEmpty()) return new ArrayList<>();

        List<String> normalizedSkills;
        try {
            normalizedSkills = normalizer.normalizeSkills(rawSkills);
        } catch (Exception e) {
            System.err.println("Skill normalization failed, falling back to raw: " + e.getMessage());
            Set<String> seen = new LinkedHashSet<>();
            normalizedSkills = new ArrayList<>();
            for (String s : rawSkills) {
                if (s != null && seen.add(s.trim().toLowerCase())) normalizedSkills.add(s.trim());
            }
        }

        List<Map<String, Object>> result = new ArrayList<>();
        for (String skill : normalizedSkills) {
            Map<String, Object> entry = new HashMap<>();
            entry.put("name", skill);

            int sourceCount = 0;
            List<String> sources = new ArrayList<>();
            for (RawRecord r : group) {
                if (r.skills == null) continue;
                for (String s : r.skills) {
                    if (s != null && s.trim().equalsIgnoreCase(skill)) {
                        sourceCount++;
                        sources.add(r.sourceType);
                        break;
                    }
                }
            }
            entry.put("confidence", confidenceScorer.scoreSkill(Math.max(sourceCount, 1), group.size()));
            entry.put("sources", sources.isEmpty() ? List.of(group.get(0).sourceType) : sources);
            result.add(entry);
        }
        return result;
    }

    private Double deriveYearsExperience(List<Map<String, String>> experience) {
        if (experience == null || experience.isEmpty()) return null;
        String earliestStart = null;
        for (var exp : experience) {
            String start = exp.get("start");
            if (start == null || !start.matches("\\d{4}-\\d{2}")) continue;
            int year = Integer.parseInt(start.substring(0, 4));
            if (year < 1950 || year > java.time.Year.now().getValue()) continue;
            if (earliestStart == null || start.compareTo(earliestStart) < 0) earliestStart = start;
        }
        if (earliestStart == null) return null;
        try {
            int startYear = Integer.parseInt(earliestStart.substring(0, 4));
            return (double) Math.max(0, java.time.Year.now().getValue() - startYear);
        } catch (Exception e) {
            return null;
        }
    }

    private String generateCandidateId(List<RawRecord> group) {
        for (RawRecord r : group) {
            if (hasEmail(r)) return "cand_" + Integer.toHexString(firstEmail(r).toLowerCase().hashCode());
        }
        for (RawRecord r : group) {
            if (r.fullName != null && !r.fullName.isBlank())
                return "cand_" + Integer.toHexString(r.fullName.toLowerCase().hashCode());
        }
        return "cand_" + UUID.randomUUID().toString().substring(0, 8);
    }

    private Map<String, String> provEntry(String field, String source, String method) {
        Map<String, String> entry = new HashMap<>();
        entry.put("field", field);
        entry.put("source", source == null ? "unknown" : source);
        entry.put("method", method);
        return entry;
    }
}