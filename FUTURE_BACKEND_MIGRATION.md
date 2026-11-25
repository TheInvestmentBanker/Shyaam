# Future Backend & Production Migration Guide

This document outlines the transition path from the current offline Room prototype to the planned production cloud backend.

## 1. Planned Production Stack

- **API Gateway & Microservices**: Node.js / NestJS with TypeScript.
- **Primary Database**: PostgreSQL with PostGIS for spatial radius queries across Indian pin codes, cities, and states.
- **Cache & Message Broker**: Redis with BullMQ for asynchronous notification dispatch and document processing queues.
- **Document Vault**: Private AWS S3 or Google Cloud Storage bucket with server-side SSE-KMS encryption and time-limited pre-signed URLs.
- **Authentication**: JWT / OAuth2 tokens with phone OTP verification and optional DigiLocker integration for verified student and citizen documentation.

## 2. Replacing the Local Repositories

Because Shyaam employs Clean Architecture with domain repository interfaces, swapping Room for the production REST/GraphQL client requires **zero changes to Composables or ViewModels**.

### Migration Steps:

1. **Implement Network Interfaces**:
   Create a `RemoteAssistanceRepository` implementing `AssistanceRepository`:
   ```kotlin
   class RemoteAssistanceRepository(
       private val apiService: ShyaamApiService,
       private val localCacheDao: AssistanceRequestDao
   ) : AssistanceRepository {
       override fun getAllRequests(): Flow<List<AssistanceRequest>> {
           // Network-bound resource pattern: emit local cached data, fetch fresh from API, update cache
           ...
       }
   }
   ```
2. **Bind via Dependency Injection (`AppContainer`)**:
   In `AppContainer.kt`, simply replace `LocalAssistanceRepository` with `RemoteAssistanceRepository`.
3. **Server-Side Enforcement**:
   Move contact disclosure validation to the backend. The API will refuse to return phone numbers or email addresses in response payloads unless a signed `ContactConsent` record exists in PostgreSQL with `status = GRANTED`.
