# Architecture Documentation — Project Shyaam

## 1. Clean Architecture Layers

```
UI Layer (Jetpack Compose + ViewModels)
    │
    ▼
Domain Layer (Use Cases, Domain Models, Repository Interfaces, State Machine)
    │
    ▼
Data Layer (Room DAOs, DataStore Preferences, Mappers, Local Repositories)
```

### Key Principles

1. **Backend Independence**:
   The UI components and ViewModels interact strictly with domain repository interfaces (`AssistanceRepository`, `ContactRepository`, `UserRepository`, `NotificationRepository`, `ModerationRepository`). No Composable or ViewModel references Room DAOs or SQLite directly.

2. **Assistance Lifecycle State Machine**:
   State transitions are validated through `AssistanceLifecycle.canTransition()`:
   ```
   DRAFT ➔ SUBMITTED ➔ UNDER_REVIEW ➔ AVAILABLE ➔ CONTACT_REQUESTED ➔ CONNECTED ➔ ASSISTANCE_IN_PROGRESS ➔ HELP_REPORTED ➔ MUTUALLY_CONFIRMED ➔ CLOSED
   ```
   Terminal or alternate paths: `REJECTED`, `WITHDRAWN`, `EXPIRED`, `DOCUMENTED`. Arbitrary jumps (e.g. `AVAILABLE` directly to `MUTUALLY_CONFIRMED`) are prevented by the business rules.

3. **Privacy by Design**:
   - Contact information is excluded from all marketplace cards and query projections.
   - Dual-step consent workflow: Donor creates `ContactRequest` ➔ Beneficiary receives notification and donor profile ➔ Beneficiary voluntarily creates `ContactConsent` with chosen channels.

4. **Extensibility for Multi-Platform**:
   Domain models (`User`, `AssistanceRequest`, `ContactRequest`, `ContactConsent`, `AssistanceRecord`) and lifecycle validation logic are decoupled from Android framework types to allow seamless parity with future iOS and Web clients.
