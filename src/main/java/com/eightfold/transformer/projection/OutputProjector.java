package com.eightfold.transformer.projection;

import com.eightfold.transformer.model.CanonicalProfile;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class OutputProjector {

    private static final Pattern ARRAY_INDEX = Pattern.compile("^(\\w+)\\[(\\d*)]$");
    private static final Pattern ARRAY_PROJECTION = Pattern.compile("^(\\w+)\\[]\\.(\\w+)$");

    private final Map<String, Function<CanonicalProfile, Object>> accessors = new HashMap<>();

    public OutputProjector() {
        accessors.put("candidate_id",       p -> p.candidateId);
        accessors.put("full_name",          p -> p.fullName);
        accessors.put("emails",             p -> p.emails);
        accessors.put("phones",             p -> p.phones);
        accessors.put("location",           p -> p.location);
        accessors.put("links",              p -> p.links);
        accessors.put("headline",           p -> p.headline);
        accessors.put("years_experience",   p -> p.yearsExperience);
        accessors.put("skills",             p -> p.skills);
        accessors.put("experience",         p -> p.experience);
        accessors.put("education",          p -> p.education);
        accessors.put("provenance",         p -> p.provenance);
        accessors.put("overall_confidence", p -> p.overallConfidence);
    }

    public Map<String, Object> project(CanonicalProfile profile, OutputConfig config)
            throws ProjectionException {
        Map<String, Object> result = new LinkedHashMap<>();

        if (config.fields != null) {
            for (OutputConfig.FieldSpec spec : config.fields) {
                Object value = resolveValue(profile, spec.sourceField());
                handleField(result, spec, value, config.on_missing);
            }
        }

        if (config.include_provenance && profile.provenance != null) {
            result.put("provenance", profile.provenance);
        }
        if (config.include_confidence) {
            result.put("overall_confidence", profile.overallConfidence);
        }

        return result;
    }

    public List<Map<String, Object>> projectAll(List<CanonicalProfile> profiles, OutputConfig config) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (CanonicalProfile profile : profiles) {
            try {
                results.add(project(profile, config));
            } catch (ProjectionException e) {
                System.err.println("Skipping candidate " + profile.candidateId +
                        " — projection failed: " + e.getMessage());
            }
        }
        return results;
    }

    private void handleField(Map<String, Object> result, OutputConfig.FieldSpec spec,
                             Object value, String onMissing) throws ProjectionException {
        boolean isMissing = (value == null)
                || (value instanceof List<?> l && l.isEmpty())
                || (value instanceof Map<?, ?> m && m.isEmpty())
                || (value instanceof String s && s.isBlank());

        if (!isMissing) {
            result.put(spec.path, value);
            return;
        }

        if (spec.required && "error".equals(onMissing)) {
            throw new ProjectionException(
                    "Required field '" + spec.path + "' (from '" + spec.sourceField() + "') is missing");
        }

        switch (onMissing) {
            case "omit" -> { /* leave out entirely */ }
            case "error" -> result.put(spec.path, null); // non-required under error policy gets null
            default -> result.put(spec.path, null);      // "null" policy, and safe default
        }
    }

    private Object resolveValue(CanonicalProfile profile, String path) {
        if (path == null || path.isBlank()) return null;

        // "skills[].name" — extract subfield from each item in a list
        Matcher projMatcher = ARRAY_PROJECTION.matcher(path);
        if (projMatcher.matches()) {
            String base = projMatcher.group(1);
            String subField = projMatcher.group(2);
            Object baseValue = accessors.getOrDefault(base, p -> null).apply(profile);
            if (!(baseValue instanceof List<?> list)) return null;

            List<Object> projected = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    Object v = map.get(subField);
                    if (v != null) projected.add(v);
                }
            }
            return projected.isEmpty() ? null : projected;
        }

        // "emails[0]" — extract one item by index
        Matcher indexMatcher = ARRAY_INDEX.matcher(path);
        if (indexMatcher.matches()) {
            String base = indexMatcher.group(1);
            String indexStr = indexMatcher.group(2);
            int index = indexStr.isEmpty() ? 0 : Integer.parseInt(indexStr);
            Object baseValue = accessors.getOrDefault(base, p -> null).apply(profile);
            if (!(baseValue instanceof List<?> list)) return null;
            if (index < 0 || index >= list.size()) return null;
            return list.get(index);
        }

        // Bare field name — "full_name", "headline", etc.
        return accessors.getOrDefault(path, p -> null).apply(profile);
    }

    public static class ProjectionException extends Exception {
        public ProjectionException(String message) { super(message); }
    }
}