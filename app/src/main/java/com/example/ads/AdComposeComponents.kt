package com.example.ads

import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.domain.model.RemoteAdConfig
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.nativead.NativeAdView

/**
 * Reserved Banner Ad slot (Shyaam_Leaderboard_Banner).
 * Uses a fixed minimum height container when enabled so ads never cause layout jumping.
 * Never shows redundant banners or overlaps primary action controls.
 */
@Composable
fun ShyaamBannerAdSlot(
    adManager: AdManager,
    modifier: Modifier = Modifier
) {
    val config by adManager.remoteConfig.collectAsState()
    val canRequestAds by adManager.canRequestAds.collectAsState()
    val isInitialized by adManager.isSdkInitialized.collectAsState()

    if (!config.bannerEnabled || !canRequestAds || !isInitialized) return

    val unitId = remember(config) { AdConfig.bannerUnitId(config) }
    val context = LocalContext.current
    val adView = remember(unitId) {
        AdView(context).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = unitId
        }
    }

    DisposableEffect(adView) {
        adView.loadAd(AdRequest.Builder().build())
        onDispose {
            adView.destroy()
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .testTag("shyaam_banner_ad_slot"),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                factory = { adView },
                modifier = Modifier.wrapContentSize()
            )
        }
    }
}

/**
 * Policy-compliant Native Advanced Ad card (Shyaam_Feed_Native) inserted strictly after every 7
 * genuine organic assistance-request cards.
 * Clearly marked "Sponsored" with distinct styling so it NEVER mimics an assistance request.
 */
@Composable
fun ShyaamNativeAdCard(
    adManager: AdManager,
    modifier: Modifier = Modifier
) {
    val config by adManager.remoteConfig.collectAsState()
    val canRequestAds by adManager.canRequestAds.collectAsState()
    val isInitialized by adManager.isSdkInitialized.collectAsState()

    if (!config.nativeFeedEnabled || !canRequestAds || !isInitialized) return

    val context = LocalContext.current
    val unitId = remember(config) { AdConfig.nativeFeedUnitId(config) }
    var loadedNativeAd by remember(unitId) { mutableStateOf<NativeAd?>(null) }

    DisposableEffect(unitId) {
        var disposed = false
        val loader = AdLoader.Builder(context, unitId)
            .forNativeAd { ad ->
                if (disposed) {
                    ad.destroy()
                } else {
                    loadedNativeAd?.destroy()
                    loadedNativeAd = ad
                }
            }
            .withAdListener(object : AdListener() {
                override fun onAdFailedToLoad(error: LoadAdError) {
                    // Silently collapse if no fill — never show broken ad chrome
                }
            })
            .withNativeAdOptions(NativeAdOptions.Builder().build())
            .build()

        loader.loadAd(AdRequest.Builder().build())

        onDispose {
            disposed = true
            loadedNativeAd?.destroy()
            loadedNativeAd = null
        }
    }

    val nativeAd = loadedNativeAd ?: return
    val textPrimary = MaterialTheme.colorScheme.onSurface.toArgb()
    val textSecondary = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val ctaBg = MaterialTheme.colorScheme.primaryContainer.toArgb()
    val ctaText = MaterialTheme.colorScheme.onPrimaryContainer.toArgb()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("shyaam_native_ad_card"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "Sponsored",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = "Advertisement · Keeps Shyaam free",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { ctx ->
                    NativeAdView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        val container = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                        }
                        val headline = TextView(ctx).apply {
                            textSize = 15f
                            setTextColor(textPrimary)
                        }
                        val body = TextView(ctx).apply {
                            textSize = 13f
                            setTextColor(textSecondary)
                            setPadding(0, 6, 0, 10)
                        }
                        val cta = Button(ctx).apply {
                            isAllCaps = false
                            setBackgroundColor(ctaBg)
                            setTextColor(ctaText)
                            gravity = Gravity.CENTER
                        }
                        container.addView(headline)
                        container.addView(body)
                        container.addView(cta)
                        addView(container)

                        this.headlineView = headline
                        this.bodyView = body
                        this.callToActionView = cta
                    }
                },
                update = { adView ->
                    (adView.headlineView as? TextView)?.text = nativeAd.headline ?: ""
                    (adView.bodyView as? TextView)?.text = nativeAd.body ?: nativeAd.advertiser ?: ""
                    val ctaBtn = adView.callToActionView as? Button
                    if (nativeAd.callToAction != null) {
                        ctaBtn?.text = nativeAd.callToAction
                        ctaBtn?.visibility = android.view.View.VISIBLE
                    } else {
                        ctaBtn?.visibility = android.view.View.GONE
                    }
                    adView.setNativeAd(nativeAd)
                }
            )
        }
    }
}

/**
 * Optional, respectful Rewarded Urgency Boost prompt for algorithmically eligible urgent requests.
 * Declining imposes zero penalty — the request remains fairly ranked in its urgency tier.
 */
@Composable
fun UrgencyBoostPromptDialog(
    durationMinutes: Int = 10,
    onWatchAdForBoost: () -> Unit,
    onContinueNormally: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onContinueNormally,
        icon = {
            Icon(
                imageVector = Icons.Default.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Optional Urgent Visibility Boost",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Your request has an urgent deadline. You can optionally watch one short ad to receive a temporary $durationMinutes-minute visibility boost within urgent requests. Declining will not reduce your normal ranking.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "One boost per request. Verified server-side via Google AdMob SSV.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onWatchAdForBoost,
                modifier = Modifier.testTag("urgency_boost_watch_ad_button")
            ) {
                Text("Watch Ad for $durationMinutes-Minute Boost")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onContinueNormally,
                modifier = Modifier.testTag("urgency_boost_continue_normally_button")
            ) {
                Text("Continue Normally")
            }
        }
    )
}
