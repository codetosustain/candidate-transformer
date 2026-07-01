package com.eightfold.transformer.extraction;

import com.eightfold.transformer.model.RawRecord;
import com.opencsv.CSVReader;

import java.io.FileReader;
import java.util.*;

public class CsvExtractor implements Extractor {

    @Override
    public RawRecord extract(String filePath) {
        RawRecord record = new RawRecord();
        record.sourceType = "csv";
        record.sourceName = filePath;
        record.emails = new ArrayList<>();
        record.phones = new ArrayList<>();
        record.skills = new ArrayList<>();
        record.experience = new ArrayList<>();
        record.education = new ArrayList<>();
        record.rawConfidence = 0.8;

        try (CSVReader reader = new CSVReader(new FileReader(filePath))) {
            String[] headers = reader.readNext();
            String[] row = reader.readNext();

            if (headers == null || row == null) {
                System.err.println("CSV is empty: " + filePath);
                return record;
            }

            Map<String, String> data = new HashMap<>();
            for (int i = 0; i < headers.length && i < row.length; i++) {
                data.put(headers[i].trim().toLowerCase(), row[i].trim());
            }

            record.fullName = data.getOrDefault("name", null);
            record.headline = data.getOrDefault("title", null);
            record.location = data.getOrDefault("location", null);

            String email = data.get("email");
            if (email != null && !email.isEmpty()) record.emails.add(email);

            String phone = data.get("phone");
            if (phone != null && !phone.isEmpty()) record.phones.add(phone);

            String company = data.get("current_company");
            if (company != null && !company.isEmpty()) {
                Map<String, String> exp = new HashMap<>();
                exp.put("company", company);
                exp.put("title", record.headline != null ? record.headline : "");
                record.experience.add(exp);
            }

        } catch (Exception e) {
            System.err.println("CSV extraction failed for " + filePath + ": " + e.getMessage());
        }

        return record;
    }
}