# Claim Service

A CRUD service for managing prior authorization claims in the medical space, built with Quarkus and following Google AIP standards.

## Architecture

- **Framework**: Quarkus 3.28.5 + Java 21
- **API**: gRPC following Google AIP standards (AIP-131 through AIP-135)
- **REST Layer**: RESTEasy Reactive wrapper for web access
- **Database**: MongoDB with Panache
- **Deployment**: Docker Compose

## Features

- **Standard CRUD Operations**: Create, Get, Update, Delete, List claims
- **Google AIP Compliant**: Follows resource-oriented design patterns
- **Dual Protocol**: Both gRPC and REST APIs
- **Pagination**: Token-based pagination for list operations
- **Field Masks**: Partial updates support via field masks

## Claim Resource

Each claim contains:
- `name`: Resource identifier (format: `claims/{claim_id}`)
- `patient_id`: Patient identifier
- `provider_id`: Provider identifier
- `processing_status`: Internal processing state (PROCESSING, READY, SUBMITTED, APPROVED, REJECTED)
- `claim_status`: Status from payer (PENDING, APPROVED, DENIED)
- `denial_reason`: Text explanation for denials
- `create_time`: Creation timestamp (auto-managed)
- `update_time`: Last update timestamp (auto-managed)

## Quick Start

### Using Docker Compose (Recommended)

```bash
# Start MongoDB and the claim service
docker-compose up -d

# Check logs
docker-compose logs -f claim-service
```

The service will be available at:
- REST API: `http://localhost:8080/v1/claims`
- gRPC: `localhost:9000`

### Local Development

```bash
# Start MongoDB separately
docker run -d -p 27017:27017 --name mongodb mongo:7

# Run in dev mode with live reload
./mvnw quarkus:dev
```

## API Usage

### REST API Examples

**Create a claim:**
```bash
curl -X POST http://localhost:8080/v1/claims \
  -H "Content-Type: application/json" \
  -d '{
    "patientId": "patient-123",
    "providerId": "provider-456",
    "processingStatus": "PROCESSING_STATUS_PROCESSING",
    "claimStatus": "CLAIM_STATUS_PENDING"
  }'
```

**Get a claim:**
```bash
curl http://localhost:8080/v1/claims/{claim_id}
```

**Update a claim:**
```bash
curl -X PATCH http://localhost:8080/v1/claims/{claim_id} \
  -H "Content-Type: application/json" \
  -d '{
    "claim": {
      "processingStatus": "PROCESSING_STATUS_SUBMITTED",
      "claimStatus": "CLAIM_STATUS_APPROVED"
    },
    "updateMask": ["processing_status", "claim_status"]
  }'
```

**Delete a claim:**
```bash
curl -X DELETE http://localhost:8080/v1/claims/{claim_id}
```

**List claims:**
```bash
curl "http://localhost:8080/v1/claims?page_size=10"
```

### gRPC API

The gRPC service is defined in `src/main/proto/claim.proto` and provides:
- `CreateClaim(CreateClaimRequest) returns (Claim)`
- `GetClaim(GetClaimRequest) returns (Claim)`
- `UpdateClaim(UpdateClaimRequest) returns (Claim)`
- `DeleteClaim(DeleteClaimRequest) returns (Empty)`
- `ListClaims(ListClaimsRequest) returns (ListClaimsResponse)`

Use tools like `grpcurl` or `BloomRPC` to interact with the gRPC API.

## Project Structure

```
src/main/
├── proto/
│   └── claim.proto              # gRPC service definition
├── java/io/claimee/
│   ├── entity/
│   │   └── ClaimEntity.java     # MongoDB entity
│   ├── repository/
│   │   └── ClaimRepository.java # Data access layer
│   ├── service/
│   │   ├── ClaimGrpcService.java # gRPC service impl
│   │   └── ClaimMapper.java      # Proto/Entity mapper
│   └── rest/
│       └── ClaimRestController.java # REST wrapper
└── resources/
    └── application.properties    # Configuration
```

## Configuration

Edit `src/main/resources/application.properties`:

```properties
# MongoDB
quarkus.mongodb.connection-string=mongodb://localhost:27017
quarkus.mongodb.database=claims_db

# Ports
quarkus.grpc.server.port=9000
quarkus.http.port=8080
```

## Building

```bash
# Compile
./mvnw clean compile

# Package
./mvnw package

# Run tests
./mvnw test
```

## Google AIP Compliance

This service follows these Google API Improvement Proposals:
- **AIP-121**: Resource-oriented design
- **AIP-131**: Standard Get method
- **AIP-132**: Standard List method with pagination
- **AIP-133**: Standard Create method
- **AIP-134**: Standard Update method with field masks
- **AIP-135**: Standard Delete method
- **AIP-140**: Field naming conventions
- **AIP-142**: Time and timestamp fields

## Technologies

- **Quarkus 3.28.5**: Application framework
- **gRPC**: High-performance RPC framework
- **MongoDB**: NoSQL database
- **Panache**: Simplified data access layer
- **RESTEasy Reactive**: Reactive REST framework
- **Protocol Buffers**: Interface definition language
