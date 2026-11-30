package com.opentune.ui.settings

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.opentune.ui.components.Artwork
import com.opentune.ui.components.FloatingCard

/**
 * Dedicated Contributors & Team page displaying the creator, collaborators,
 * testers, promoters, and open-source contribution links.
 */
@Composable
fun ContributorsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val scroll = rememberScrollState()

    fun openUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    FloatingCard(
        onDismiss = onDismiss,
        title = "Contributors & Team",
        subtitle = "The minds and hands behind OpenBlast",
        expandable = true,
        fitContent = false,
        fullFraction = 1f,
        openFraction = com.opentune.ui.components.OPEN_FRACTION,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Core Team Header
            Text(
                "Core Team & Collaborators",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = c.primary,
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp),
            )

            // Masthan Valli Card
            ContributorCard(
                name = "Masthan Valli",
                handle = "@Masthan008",
                role = "Creator & Lead Developer",
                roleColor = c.primary,
                avatarUrl = "https://avatars.githubusercontent.com/u/103884727?v=4",
                description = "Founder & lead architect. Engineered the audio playback engine, DSP waveform visualizer, Vivo OriginOS dynamic capsule, Android TV edition, and multi-platform core architecture.",
                onOpen = { openUrl("https://github.com/Masthan008") },
            )

            // Revanth K Card
            ContributorCard(
                name = "Revanth K",
                handle = "@rk630",
                role = "Collaborator & Core Contributor",
                roleColor = c.tertiary,
                avatarUrl = "https://avatars.githubusercontent.com/u/139606316?v=4",
                description = "Official repository collaborator and core contributor. Helps build features, optimize components, review code, and enhance OpenBlast's capabilities.",
                onOpen = { openUrl("https://github.com/rk630") },
            )

            // Testing & Outreach Header
            Text(
                "Testers & Community Promoters",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = c.primary,
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
            )

            // Testers Card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.surfaceContainer)
                    .border(1.dp, c.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(c.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Groups, null, tint = c.onSecondaryContainer, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Akshay · Akhil · Ganesh", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("Pre-release Testing & Promotion", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
                Text(
                    "Dedicated testers conducting real-world hardware verification, audio performance testing, and community outreach to keep OpenBlast stable and fast.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                )
            }

            // Open Source Contribution CTA
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.primaryContainer.copy(alpha = 0.35f))
                    .border(1.dp, c.primary.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(c.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Code, null, tint = c.onPrimary, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Contribute to OpenBlast", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("Free, open source & community driven", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                    }
                }
                Text(
                    "OpenBlast is built openly on GitHub. Contributions such as code improvements, bug reports, and translations are always welcome.",
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { openUrl("https://github.com/Masthan008/OpenBeat") },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Star, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("GitHub", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { openUrl("https://github.com/Masthan008/OpenBeat/issues") },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.BugReport, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Issues", maxLines = 1)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ContributorCard(
    name: String,
    handle: String,
    role: String,
    roleColor: androidx.compose.ui.graphics.Color,
    avatarUrl: String,
    description: String,
    onOpen: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(c.surfaceContainer)
            .border(1.dp, c.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(
                url = avatarUrl,
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, roleColor, CircleShape),
                shape = CircleShape,
                placeholder = Icons.Rounded.Person,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Rounded.Verified,
                        contentDescription = "Verified Contributor",
                        tint = roleColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    handle,
                    style = MaterialTheme.typography.bodySmall,
                    color = roleColor,
                    fontWeight = FontWeight.Medium,
                )
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(roleColor.copy(alpha = 0.15f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        role,
                        style = MaterialTheme.typography.labelSmall,
                        color = roleColor,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "Open GitHub profile",
                tint = c.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp),
            )
        }
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = c.onSurfaceVariant,
            lineHeight = 18.sp,
        )
    }
}
