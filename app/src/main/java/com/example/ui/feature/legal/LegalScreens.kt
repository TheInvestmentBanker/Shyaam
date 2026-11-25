package com.example.ui.feature.legal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.PrimaryForestGreen
import com.example.ui.theme.SecondaryMint
import com.example.ui.theme.StatusError

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegalCenterScreen(
    initialSection: String = "terms",
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sections = listOf(
        "Terms of Use",
        "Donor Agreement",
        "Beneficiary Agreement",
        "Privacy Policy",
        "Anti-Fraud Policy",
        "Grievance Policy",
        "Safety Guidelines"
    )

    var selectedTab by remember {
        mutableStateOf(
            when (initialSection) {
                "donor" -> 1
                "beneficiary" -> 2
                "privacy" -> 3
                "anti_fraud" -> 4
                "grievance" -> 5
                "safety" -> 6
                else -> 0
            }
        )
    }

    Scaffold(
        modifier = modifier.testTag("legal_center_screen"),
        topBar = {
            TopAppBar(
                title = { Text("Legal & Safety Policies") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(imageVector = Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                edgePadding = 16.dp,
                indicator = { tabPositions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = PrimaryForestGreen
                    )
                }
            ) {
                sections.forEachIndexed { idx, title ->
                    Tab(
                        selected = (selectedTab == idx),
                        onClick = { selectedTab = idx },
                        text = {
                            Text(
                                text = title,
                                fontSize = 13.sp,
                                fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTab == idx) PrimaryForestGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Mandatory Disclaimer
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = SecondaryMint.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Core Platform Principles (Mandatory Notice)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = PrimaryForestGreen)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "• Shyaam is 100% free to use. Zero registration fees, platform fees, or commissions.\n• Shyaam holds zero money. There are NO payment gateways, UPI, or bank integrations.\n• Preferred assistance is direct bill payment to official institutional channels.\n• Contact information is shared only upon explicit voluntary beneficiary consent.",
                            style = MaterialTheme.typography.bodySmall,
                            lineHeight = 18.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                when (selectedTab) {
                    0 -> TermsOfUseContent()
                    1 -> DonorAgreementContent()
                    2 -> BeneficiaryAgreementContent()
                    3 -> PrivacyPolicyContent()
                    4 -> AntiFraudContent()
                    5 -> GrievancePolicyContent()
                    6 -> SafetyGuidelinesContent()
                }

                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun TermsOfUseContent() {
    Text(text = "1. General Terms of Use", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
    Spacer(modifier = Modifier.height(8.dp))
    PolicyParagraph("Shyaam is an open social connection platform facilitating discovery of legitimate financial assistance opportunities across India. The application connects beneficiaries seeking help with legitimate outstanding bills to donors who wish to independently offer direct assistance.")
    PolicyParagraph("1.1 Non-Financial Intermediary: Shyaam does not operate a payment gateway, digital wallet, escrow service, or banking facility. No funds are collected, pooled, held, or disbursed by Shyaam or its operators.")
    PolicyParagraph("1.2 Independence of Users: All agreements, communications, and settlements between donors and beneficiaries are strictly independent. Shyaam does not guarantee that any beneficiary will receive help, nor does it guarantee the solvency, character, or intentions of any donor.")
    PolicyParagraph("1.3 Prohibited Conduct: Any use of the platform for commercial solicitation, deceptive fundraising, money laundering, fund-forwarding, or harassment constitutes an immediate violation resulting in permanent account suspension.")
}

@Composable
private fun DonorAgreementContent() {
    Text(text = "2. Donor & Supporter Agreement", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
    Spacer(modifier = Modifier.height(8.dp))
    PolicyParagraph("2.1 Voluntary Assistance: Donors acknowledge that all assistance provided is strictly voluntary and altruistic without expectation of financial return, equity, or interest.")
    PolicyParagraph("2.2 Direct Institutional Settlement: Donors agree that the preferred, safest method of assistance is direct online payment to the official biller or educational institution using official bill references (e.g. university payment portal, state electricity board consumer number).")
    PolicyParagraph("2.3 Respect for Beneficiary Consent: Donors must not solicit private contact information outside the consent flow. If a beneficiary declines a contact request, the donor must respect the decision immediately.")
}

@Composable
private fun BeneficiaryAgreementContent() {
    Text(text = "3. Beneficiary / Help Seeker Agreement", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
    Spacer(modifier = Modifier.height(8.dp))
    PolicyParagraph("3.1 Truthfulness of Claims: Beneficiaries certify that all bills, invoices, amounts, and explanations submitted represent genuine, outstanding obligations incurred with legitimate institutions.")
    PolicyParagraph("3.2 Right to Privacy: Beneficiaries maintain full autonomy over their contact disclosure. Beneficiaries may revoke contact consent at any time through their Activity settings.")
    PolicyParagraph("3.3 Prohibited Demands: Beneficiaries must never demand cash advances, personal fund transfers, or unauthorized payments from donors.")
}

@Composable
private fun PrivacyPolicyContent() {
    Text(text = "4. Privacy Policy & Zero-Disclosure Design", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
    Spacer(modifier = Modifier.height(8.dp))
    PolicyParagraph("4.1 Zero Public Contact Disclosure: Phone numbers, email addresses, WhatsApp numbers, residential street addresses, and government identification numbers are NEVER publicly displayed on the discovery marketplace or leaderboards.")
    PolicyParagraph("4.2 Dual-Step Consent: Contact info is only disclosed when a beneficiary explicitly accepts an individual donor's request and explicitly checks which channels to share.")
    PolicyParagraph("4.3 Encrypted Transit, Private Storage & Consent Controls: All communication uses HTTPS/TLS encryption. Uploaded bill documents are stored privately on access-controlled servers and are never publicly indexed. Users may revoke contact consent, update profile visibility, manage advertising consent via Google UMP, or permanently delete their account at any time.")
}

@Composable
private fun AntiFraudContent() {
    Text(text = "5. Anti-Fraud & Prohibited Activities", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
    Spacer(modifier = Modifier.height(8.dp))
    PolicyParagraph("Shyaam strictly prohibits:")
    PolicyBullet("Money Mule Recruitment: Never ask another user to receive money into an account and forward it elsewhere.")
    PolicyBullet("Credential Requests: Never request bank OTPs, UPI PINs, net banking passwords, or debit card CVVs.")
    PolicyBullet("Altered Documents: Uploading forged, altered, or fabricated bills is strictly prohibited.")
    PolicyBullet("Advance Fee Fraud: Requesting processing fees or registration charges is prohibited.")
}

@Composable
private fun GrievancePolicyContent() {
    Text(text = "6. Grievance & Reporting Policy", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
    Spacer(modifier = Modifier.height(8.dp))
    PolicyParagraph("6.1 Community Reporting: Users can report any suspicious request, altered invoice, or unsolicited harassment directly from the request details or activity pages.")
    PolicyParagraph("6.2 Human Review: All safety reports are examined by community desk administrators. Disputed assistance records are held from leaderboard calculations pending manual review.")
    PolicyParagraph("6.3 Emergency Contacts: In the event of fraudulent attempts or financial extortion, users are advised to report immediately to Indian National Cyber Crime portal (cybercrime.gov.in / 1930).")
}

@Composable
private fun SafetyGuidelinesContent() {
    Text(text = "7. Community Safety Guidelines", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
    Spacer(modifier = Modifier.height(8.dp))
    PolicyBullet("Always verify the official portal: When settling a bill, verify the official university or electricity board website URL directly.")
    PolicyBullet("Never pay into unknown personal accounts without verification.")
    PolicyBullet("Keep all initial discussions polite, dignified, and focused on institutional settlement.")
}

@Composable
private fun PolicyParagraph(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        lineHeight = 22.sp,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

@Composable
private fun PolicyBullet(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(text = "•", fontWeight = FontWeight.Bold, color = PrimaryForestGreen, fontSize = 16.sp)
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium, lineHeight = 20.sp)
    }
}
