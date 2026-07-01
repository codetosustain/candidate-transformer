package com.eightfold.transformer.normalization;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

public class Normalizer {

    private final PhoneNumberUtil phoneUtil = PhoneNumberUtil.getInstance();

    // Cache of ISO code -> English display name, built once at startup from the JDK's
    // own Locale data (covers all 195 ISO-3166 countries, not a hand-typed subset).
    private final Map<String, String> isoToName = new HashMap<>();
    private final Map<String, String> nameToIso = new HashMap<>();

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM"),
            DateTimeFormatter.ofPattern("yyyy/MM"),
            DateTimeFormatter.ofPattern("MM/yyyy"),
            DateTimeFormatter.ofPattern("MM-yyyy"),
            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH),   // "January 2022"
            DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH),    // "Jan 2022"
            DateTimeFormatter.ofPattern("MMM. yyyy", Locale.ENGLISH),   // "Jan. 2022"
            DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH), // "15 January 2022"
            DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH) // "January 15, 2022"
    );

    // Well-known 2-letter US state codes, checked BEFORE country resolution for
    // "City, ST" style locations — see normalizeLocation for why this ordering matters.
    private static final Set<String> US_STATE_CODES = Set.of(
            "AL","AK","AZ","AR","CA","CO","CT","DE","FL","GA","HI","ID","IL","IN","IA",
            "KS","KY","LA","ME","MD","MA","MI","MN","MS","MO","MT","NE","NV","NH","NJ",
            "NM","NY","NC","ND","OH","OK","OR","PA","RI","SC","SD","TN","TX","UT","VT",
            "VA","WA","WV","WI","WY"
    );

    // Lazily-constructed embedding-based skill normalizer — expensive (loads a model),
    // so it's only created the first time normalizeSkills() is actually called.
    private SkillNormalizer skillNormalizer;

    public Normalizer() {
        for (String iso : Locale.getISOCountries()) {
            Locale locale = new Locale("en", iso);
            String displayName = locale.getDisplayCountry(Locale.ENGLISH);
            isoToName.put(iso, displayName);
            nameToIso.put(displayName.toLowerCase(), iso);
        }
        // A handful of common informal names the JDK doesn't recognize by default.
        nameToIso.put("usa", "US");
        nameToIso.put("us", "US");
        nameToIso.put("uk", "GB");
        nameToIso.put("uae", "AE");
        nameToIso.put("south korea", "KR");
        nameToIso.put("north korea", "KP");
        nameToIso.put("russia", "RU");
        nameToIso.put("vietnam", "VN");
    }

    // ---------------- PHONE ----------------

    /**
     * Normalizes a raw phone string to E.164 format (e.g. +919876543210).
     * Returns null if the number can't be parsed — never invents a value.
     * defaultRegion is used when the number has no country code (e.g. "9876543210" → assume IN).
     */
    public String normalizePhone(String rawPhone, String defaultRegion) {
        if (rawPhone == null || rawPhone.isBlank()) return null;
        try {
            PhoneNumber number = phoneUtil.parse(rawPhone, defaultRegion);
            if (!phoneUtil.isValidNumber(number)) {
                System.err.println("Invalid phone number, skipping: " + rawPhone);
                return null;
            }
            return phoneUtil.format(number, PhoneNumberUtil.PhoneNumberFormat.E164);
        } catch (NumberParseException e) {
            System.err.println("Could not parse phone '" + rawPhone + "': " + e.getMessage());
            return null;
        }
    }

    // ---------------- DATE ----------------

    /**
     * Tries each known format in turn. Each formatter either parses the string
     * correctly or fails cleanly — no partial or ambiguous matches. Unrecognized
     * formats return null rather than guessing.
     */
    public String normalizeDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) return null;
        String trimmed = rawDate.trim();
        String lower = trimmed.toLowerCase();

        if (lower.equals("present") || lower.equals("current") || lower.equals("ongoing")) {
            return null; // still active — no end date, not an error
        }

        for (DateTimeFormatter fmt : DATE_FORMATS) {
            try {
                YearMonth ym = YearMonth.parse(trimmed, fmt);
                return ym.toString(); // always normalizes to YYYY-MM
            } catch (DateTimeParseException ignored) {
                // try the next format
            }
        }

        // Year-only fallback — documented assumption: defaults to January.
        if (trimmed.matches("\\d{4}")) {
            return trimmed + "-01";
        }

        System.err.println("Could not normalize date: " + rawDate);
        return null; // never invent a date we can't parse
    }

    // ---------------- COUNTRY ----------------

    /**
     * Resolves a free-text country string to ISO-3166 alpha-2.
     * Uses the JDK's own Locale data (all 195 countries) rather than a hand-typed map,
     * plus a small alias list for everyday informal names the JDK doesn't carry.
     *
     * EDGE CASE FIX: the substring-contains fallback that previously existed here was
     * too loose — short strings like "OR" (a US state code) could false-positive match
     * against an unrelated country's name. Substring fallback now only applies to
     * strings of at least 4 characters, where false-positive risk is much lower. A
     * 2-letter string that isn't a real ISO code returns null rather than guessing.
     */
    public String normalizeCountry(String rawCountry) {
        if (rawCountry == null || rawCountry.isBlank()) return null;
        String trimmed = rawCountry.trim();

        if (trimmed.length() == 2) {
            String upper = trimmed.toUpperCase();
            if (isoToName.containsKey(upper)) return upper;
            return null; // a 2-letter string that isn't a real ISO code — don't guess further
        }

        String lower = trimmed.toLowerCase();
        if (nameToIso.containsKey(lower)) {
            return nameToIso.get(lower);
        }

        // Substring fallback only for longer strings (e.g. "Republic of India"),
        // where false-positive risk from short ambiguous substrings is much lower.
        if (lower.length() >= 4) {
            for (Map.Entry<String, String> entry : nameToIso.entrySet()) {
                if (entry.getKey().length() >= 4 &&
                        (lower.contains(entry.getKey()) || entry.getKey().contains(lower))) {
                    return entry.getValue();
                }
            }
        }

        return null; // genuinely unrecognized — stays null, never guessed
    }

    // ---------------- LOCATION ----------------

    /**
     * Parses a free-text location string like "Bangalore, India" or "Portland, OR"
     * into a {city, region, country} map. Best-effort — missing parts stay null.
     *
     * EDGE CASE FIX: a small set of well-known 2-letter US state codes is checked
     * BEFORE attempting country resolution, since "OR", "CA", "GA", etc. are
     * genuinely ambiguous as bare 2-letter strings (CA could mean Canada; GA could
     * mean Georgia-the-country) and US state context should win when the overall
     * pattern looks like "City, ST" (no third comma-separated part).
     */
    public Map<String, String> normalizeLocation(String rawLocation) {
        Map<String, String> result = new HashMap<>();
        result.put("city", null);
        result.put("region", null);
        result.put("country", null);

        if (rawLocation == null || rawLocation.isBlank()) return result;

        String[] parts = rawLocation.split(",");
        for (int i = 0; i < parts.length; i++) parts[i] = parts[i].trim();

        if (parts.length == 1) {
            result.put("city", parts[0]);
        } else if (parts.length == 2) {
            result.put("city", parts[0]);
            String second = parts[1];

            // Check known US state codes BEFORE attempting country resolution —
            // this is the fix for the "Portland, OR" -> wrong-country bug.
            if (US_STATE_CODES.contains(second.toUpperCase())) {
                result.put("region", second.toUpperCase());
            } else {
                String countryCode = normalizeCountry(second);
                if (countryCode != null) {
                    result.put("country", countryCode);
                } else {
                    result.put("region", second); // fallback: treat as region, not invented as country
                }
            }
        } else if (parts.length >= 3) {
            result.put("city", parts[0]);
            result.put("region", parts[1]);
            result.put("country", normalizeCountry(parts[parts.length - 1]));
        }

        return result;
    }

    // ---------------- SKILLS (delegates to embedding-based normalizer) ----------------

    /**
     * Normalizes a list of skills via the embedding-based SkillNormalizer.
     * Lazily constructs the embedding model on first call, since loading it is
     * expensive and shouldn't happen unless skills are actually being normalized.
     */
    public List<String> normalizeSkills(List<String> rawSkills) throws Exception {
        if (skillNormalizer == null) {
            skillNormalizer = new SkillNormalizer();
        }
        return skillNormalizer.normalizeSkills(rawSkills);
    }

    /**
     * Normalizes a single skill via the embedding-based SkillNormalizer.
     */
    public String normalizeSkill(String rawSkill) throws Exception {
        if (skillNormalizer == null) {
            skillNormalizer = new SkillNormalizer();
        }
        return skillNormalizer.normalizeSkill(rawSkill);
    }

    /**
     * Releases the embedding model. Call once, when the whole pipeline run is done —
     * not per-candidate, since reloading the model per candidate would be very slow.
     */
    public void closeSkillNormalizer() {
        if (skillNormalizer != null) {
            skillNormalizer.close();
        }
    }
}