# MedVault Claims Processor

Insurance claims processing and medical billing engine built with Spring Boot.

## Overview

The Claims Processor handles the full lifecycle of healthcare insurance claims -- from initial drafting through submission, adjudication, payment, denial, and appeal. It implements standard medical billing logic aligned with US healthcare industry standards.

### Key Capabilities

- **EDI 837/835 Support** -- Claim submission (837P/837I) and remittance advice (835) data models for professional, institutional, dental, and pharmacy claim types
- **CPT/ICD-10 Code Validation** -- Validates procedure codes (CPT) and diagnosis codes (ICD-10) with CCI bundling rule enforcement
- **Insurance Eligibility Verification** -- EDI 270/271 eligibility inquiry workflow with benefit detail parsing (deductible, copay, coinsurance, out-of-pocket max)
- **Patient Responsibility Calculation** -- Applies deductible, copay, coinsurance, and out-of-pocket maximums per the patient's benefit plan
- **Payer Integration** -- Structured for clearinghouse connectivity (Change Healthcare, Availity, Waystar)
- **Denial Management** -- Tracks denial reason codes and supports the appeal workflow

## Tech Stack

- Java 21
- Spring Boot 3.2
- Spring Data JPA / PostgreSQL
- Apache Kafka (event streaming for claim state changes)
- springdoc-openapi (Swagger UI)
- Lombok

## Getting Started

### Prerequisites

- JDK 21+
- PostgreSQL 15+
- Apache Kafka (optional, for event streaming)

### Run Locally

```bash
# Build
mvn clean package

# Run
java -jar target/claims-processor-1.0.0-SNAPSHOT.jar
```

### Docker

```bash
docker build -t medvault/claims-processor .
docker run -p 8080:8080 \
  -e DB_PASSWORD=secret \
  -e KAFKA_BOOTSTRAP_SERVERS=kafka:9092 \
  medvault/claims-processor
```

### API Documentation

Once running, Swagger UI is available at: `http://localhost:8080/swagger-ui.html`

## API Endpoints

| Method | Path | Description |
|--------|------|-------------|
| POST   | `/api/v1/claims` | Create a new claim (DRAFT) |
| GET    | `/api/v1/claims/{id}` | Get claim by ID |
| GET    | `/api/v1/claims` | List claims (filter by status, payer, patient, date range) |
| PUT    | `/api/v1/claims/{id}` | Update a DRAFT claim |
| POST   | `/api/v1/claims/{id}/submit` | Submit claim for processing |
| POST   | `/api/v1/claims/{id}/appeal` | Appeal a denied claim |
| GET    | `/api/v1/patients/{patientId}/claims` | List claims for a patient |
| POST   | `/api/v1/eligibility/verify` | Verify insurance eligibility |

## License

Proprietary -- MedVault Health Technologies
