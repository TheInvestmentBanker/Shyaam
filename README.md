# Shyaam (श्याम) — Social Assistance Discovery & Connection Platform

> **"Connecting people. Inspiring humanity."**  
> Inspired by the compassionate ethos of Baba Shyaam ("Haare Ka Sahara"), universal and open to everyone across India irrespective of background.

---

## 1. What Shyaam Does

Shyaam is a native Android application prototype built with **Kotlin** and **Jetpack Compose**. It provides a dignified, secure marketplace connecting:

1. **Beneficiaries / Help Seekers**: People experiencing genuine financial difficulties with legitimate outstanding bills (e.g., university tuition fees, domestic electricity, municipal water connection charges, hospital diagnostic invoices).
2. **Donors / Supporters**: Individuals who want to independently discover verified assistance opportunities and directly settle bills with official institutions.

---

## 2. Fundamental Safety & Business Rules

- **100% Free**: Zero registration fees, zero platform fees, and zero commissions.
- **Zero In-App Financial Handling**: There are **no payment gateways**, **no UPI**, **no wallets**, and **no bank integrations**. Shyaam never holds or distributes money.
- **Preferred Method**: Direct payment to the actual educational institution, electricity board, or hospital via its official portal using the bill reference number.
- **Privacy by Default**: Contact details (phone, WhatsApp, email) are **never publicly visible**.
- **Consent-Gated Communication**: A donor can send an "Offer Help" request with an optional introductory note. Only when the beneficiary **explicitly accepts** can they choose which communication channel to share.
- **Anti-Fraud Standards**: Strict rules prohibit money-mule schemes, requesting advance fees, passwords, OTPs, or UPI PINs.

---

## 3. Technology Stack & Architecture

- **UI**: 100% Jetpack Compose with Material Design 3 (M3).
- **Architecture**: Clean Architecture + MVVM (Model-View-ViewModel) with decoupled repository interfaces.
- **Local Persistence**: Android Room Database (Offline prototype).
- **Preferences**: Jetpack DataStore Preferences (theme setting, active role, leaderboard anonymity, default visibility).
- **Adaptive Launcher Icon**: Custom Material You adaptive icon with custom foreground visual asset.
- **Testing**: JUnit local unit tests & Robolectric JVM tests.

---

## 4. Demo Accounts & Walkthrough

The prototype includes pre-configured demonstration accounts for immediate evaluation:

- **Donor Persona**:
  - Name: **Arjun Mehta**
  - City: **Chandigarh, Punjab**
  - Experience: Browse 15 realistic Indian requests, apply state & category filters, send help offers.
- **Beneficiary Persona**:
  - Name: **Neha Sharma**
  - City: **Patiala, Punjab**
  - Experience: Create multi-step assistance requests, manage consent requests from donors, confirm direct settlements.
- **Community Desk / Admin**:
  - Access the **Demonstration Admin Dashboard** to verify requests, inspect documents, review safety reports, and inspect the real-time audit event trail.

Use the convenient **Demo Mode Role Switcher** at the top of the Home and Profile screens to toggle roles instantly.

---

## 5. How to Build & Run in Android Studio

1. Download or clone the project repository.
2. Open the project in **Android Studio Ladybug (or newer)**.
3. Gradle will sync automatically using Gradle Kotlin DSL and pre-configured JDK 17/21.
4. Run `app` on any Android emulator or physical device running **Android 8.0 (API 26) or higher**.
5. To execute unit and Robolectric tests:
   ```bash
   gradle testDebugUnitTest
   ```
