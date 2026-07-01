# Multi-Source Candidate Data Transformer



## Overview

This project ingests candidate data from multiple sources, transforms it into a unified canonical profile, normalizes inconsistent values, merges duplicate records, tracks provenance and confidence, and produces configurable JSON output.

Supported input sources:

- Recruiter CSV
- GitHub Profile (Public API)
- LinkedIn JSON

---

# Features

- Multi-source candidate ingestion
- Automatic duplicate detection & merging
- Phone normalization (E.164)
- Date normalization (YYYY-MM)
- Country normalization (ISO-3166)
- Skill normalization using sentence embeddings
- Provenance tracking
- Confidence scoring
- Configurable output schema
- JSON schema validation

---

# Architecture

```text
                +----------------+
                |  Input Sources |
                +----------------+
               /        |         \
          Recruiter   GitHub   LinkedIn
             CSV        API       JSON
                  \      |      /
                   \     |     /
                    +-------------+
                    | Extractors  |
                    +-------------+
                           |
                           v
                    +-------------+
                    | RawRecord   |
                    +-------------+
                           |
                           v
                    +-------------+
                    | Normalizer  |
                    +-------------+
                           |
                           v
                    +----------------+
                    | CandidateMerger|
                    +----------------+
                           |
                           v
                  +--------------------+
                  | Confidence Scorer  |
                  +--------------------+
                           |
                           v
                 +----------------------+
                 | Output Projector     |
                 +----------------------+
                           |
                           v
                 +----------------------+
                 | Schema Validator     |
                 +----------------------+
                           |
                           v
                      Final JSON
```

---

# Technologies Used

| Component | Library |
|-----------|----------|
| Language | Java 21 |
| Build Tool | Maven 3.9 |
| JSON | Jackson 2.17.1 |
| CSV | OpenCSV 5.9 |
| Phone Parsing | Google libphonenumber |
| Embeddings | DJL 0.31.1 |
| Model | all-MiniLM-L6-v2 |

---

# Supported Sources

| Source | Type |
|---------|------|
| Recruiter CSV | Structured |
| GitHub Profile | Unstructured |
| LinkedIn JSON | Unstructured |

---

# Canonical Output Schema

```json
{
  "candidate_id": "string",
  "full_name": "string",
  "emails": ["string"],
  "phones": ["string"],
  "location": {
    "city": "string",
    "region": "string",
    "country": "ISO-3166"
  },
  "headline": "string",
  "skills": [
    {
      "name": "string",
      "confidence": 0.95,
      "sources": ["github"]
    }
  ],
  "experience": [],
  "education": [],
  "provenance": [],
  "overall_confidence": 0.92
}
```

---

# Build

```bash
mvn clean package
```

---

# Run

Example using CSV + LinkedIn:

```bash
java -jar target/candidate-transformer-fat.jar \
--csv src/main/resources/recruiter.csv \
--linkedin src/main/resources/linkedin_sample.json \
--config src/main/resources/config.json
```

PowerShell:

```powershell
java -jar target\candidate-transformer-fat.jar --csv src\main\resources\recruiter.csv --linkedin src\main\resources\linkedin_sample.json --config src\main\resources\config.json
```

---

# Runtime Configuration

Example:

```json
{
  "fields": [
    {
      "path": "full_name",
      "required": true
    },
    {
      "path": "primary_email",
      "from": "emails[0]"
    },
    {
      "path": "skills",
      "from": "skills[].name"
    }
  ],
  "include_confidence": true,
  "include_provenance": true,
  "on_missing": "null"
}
```

Supported options:

- Field selection
- Field renaming
- Confidence toggle
- Provenance toggle
- Missing-value policy (null / omit / error)

---

# Sample Files

```
src/main/resources/
│
├── recruiter.csv
├── linkedin_sample.json
├── config.json
└── skill_embeddings.json
```

---

# Design Decisions

- Email is the primary identity key.
- Name + corroborating evidence is used when email is unavailable.
- Structured sources are preferred for identity fields.
- Unstructured sources are preferred for rich content (skills, experience).
- Every output field includes provenance and confidence where applicable.

---

# Edge Cases

- Missing input source
- Invalid phone numbers
- Unknown countries
- Duplicate experience records
- Missing candidate identifiers
- Skill embedding failures

---

# Known Limitations

- LinkedIn live scraping is not implemented.
- First execution downloads the embedding model (~90 MB).
- Skill taxonomy currently contains 41 canonical skills.
- Resume PDF extraction is outside the scope of this assignment.

---

# Author

**Eightfold Engineering Internship Assignment**

Java • Maven • DJL • Jackson • OpenCSV • libphonenumber