package com.eightfold.transformer.extraction;

import com.eightfold.transformer.model.RawRecord;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;

public class GitHubExtractor implements Extractor {

    private static final String GITHUB_API = "https://api.github.com/users/";
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    @Override
    public RawRecord extract(String githubUsername) {
        RawRecord record = new RawRecord();
        record.sourceType = "github";
        record.sourceName = githubUsername;
        record.emails = new ArrayList<>();
        record.phones = new ArrayList<>();
        record.skills = new ArrayList<>();
        record.experience = new ArrayList<>();
        record.education = new ArrayList<>();
        record.rawConfidence = 0.6; // unstructured = lower confidence

        try {
            // Step 1 — fetch user profile
            JsonNode profile = fetchJson(GITHUB_API + githubUsername);
            if (profile == null) return record;

            record.fullName    = getText(profile, "name");
            record.headline    = getText(profile, "bio");
            record.location    = getText(profile, "location");
            record.githubUrl   = getText(profile, "html_url");

            String blog = getText(profile, "blog");
            if (blog != null && !blog.isEmpty()) {
                if (record.skills == null) record.skills = new ArrayList<>();
            }

            // Step 2 — fetch repositories to extract languages as skills
            JsonNode repos = fetchJson(GITHUB_API + githubUsername + "/repos?per_page=30");
            if (repos != null && repos.isArray()) {
                Set<String> languages = new LinkedHashSet<>();
                for (JsonNode repo : repos) {
                    String lang = getText(repo, "language");
                    if (lang != null && !lang.isEmpty()) {
                        languages.add(lang);
                    }
                }
                record.skills = new ArrayList<>(languages);
            }

            System.out.println("GitHub extraction successful for: " + githubUsername);

        } catch (Exception e) {
            System.err.println("GitHub extraction failed for " + githubUsername + ": " + e.getMessage());
        }

        return record;
    }

    private JsonNode fetchJson(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Accept", "application/vnd.github.v3+json")
                    .header("User-Agent", "candidate-transformer")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() == 200) {
                return mapper.readTree(response.body());
            } else {
                System.err.println("GitHub API returned: " + response.statusCode() + " for " + url);
                return null;
            }

        } catch (Exception e) {
            System.err.println("HTTP request failed: " + e.getMessage());
            return null;
        }
    }

    private String getText(JsonNode node, String field) {
        JsonNode val = node.get(field);
        if (val == null || val.isNull()) return null;
        return val.asText().trim();
    }
}
