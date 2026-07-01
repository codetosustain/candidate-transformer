package com.eightfold.transformer.extraction;

import com.eightfold.transformer.model.RawRecord;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LinkedIn has no public API and blocks live scraping.
 * This extractor accepts either:
 *   1) a local JSON file with profile fields (preferred, structured-ish), or
 *   2) a local saved HTML file, from which it does a best-effort regex extraction.
 * Both paths degrade gracefully — missing fields become null, never invented.
 */
public class LinkedInExtractor implements Extractor {

    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public RawRecord extract(String filePath) {
        RawRecord record = new RawRecord();
        record.sourceType = "linkedin";
        record.sourceName = filePath;
        record.emails = new ArrayList<>();
        record.phones = new ArrayList<>();
        record.skills = new ArrayList<>();
        record.experience = new ArrayList<>();
        record.education = new ArrayList<>();
        record.rawConfidence = 0.6;

        try {
            File file = new File(filePath);
            if (!file.exists()) {
                System.err.println("LinkedIn source not found: " + filePath);
                return record;
            }

            if (filePath.toLowerCase().endsWith(".json")) {
                extractFromJson(file, record);
            } else if (filePath.toLowerCase().endsWith(".html") || filePath.toLowerCase().endsWith(".htm")) {
                extractFromHtml(file, record);
            } else {
                System.err.println("Unsupported LinkedIn source format: " + filePath);
            }

        } catch (Exception e) {
            System.err.println("LinkedIn extraction failed for " + filePath + ": " + e.getMessage());
        }

        return record;
    }

    private void extractFromJson(File file, RawRecord record) throws IOException {
        JsonNode root = mapper.readTree(file);

        record.fullName = getText(root, "name");
        record.headline = getText(root, "headline");
        record.location = getText(root, "location");
        record.linkedinUrl = getText(root, "profileUrl");

        JsonNode experienceNode = root.get("experience");
        if (experienceNode != null && experienceNode.isArray()) {
            for (JsonNode exp : experienceNode) {
                Map<String, String> e = new HashMap<>();
                e.put("company", getText(exp, "company"));
                e.put("title", getText(exp, "title"));
                e.put("start", getText(exp, "start"));
                e.put("end", getText(exp, "end"));
                record.experience.add(e);
            }
        }

        JsonNode educationNode = root.get("education");
        if (educationNode != null && educationNode.isArray()) {
            for (JsonNode edu : educationNode) {
                Map<String, String> e = new HashMap<>();
                e.put("institution", getText(edu, "institution"));
                e.put("degree", getText(edu, "degree"));
                e.put("field", getText(edu, "field"));
                e.put("end_year", getText(edu, "endYear"));
                record.education.add(e);
            }
        }
    }

    private void extractFromHtml(File file, RawRecord record) throws IOException {
        String html = Files.readString(Paths.get(file.getPath()));

        // Best-effort regex extraction — fragile by nature, documented as a known limitation.
        record.fullName = extractFirstMatch(html, "<title>(.*?)\\s*\\|\\s*LinkedIn</title>");
        record.headline = extractFirstMatch(html, "\"headline\"\\s*:\\s*\"(.*?)\"");
        record.location = extractFirstMatch(html, "\"locationName\"\\s*:\\s*\"(.*?)\"");

        if (record.fullName == null) {
            System.err.println("Could not extract name from LinkedIn HTML — structure may have changed.");
        }
    }

    private String extractFirstMatch(String text, String regex) {
        Pattern p = Pattern.compile(regex);
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    private String getText(JsonNode node, String field) {
        if (node == null) return null;
        JsonNode val = node.get(field);
        if (val == null || val.isNull()) return null;
        return val.asText().trim();
    }
}