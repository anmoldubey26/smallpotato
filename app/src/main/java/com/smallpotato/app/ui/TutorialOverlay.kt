package com.smallpotato.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smallpotato.app.ui.theme.PotatoMotion
import com.smallpotato.app.ui.theme.rememberReducedMotion

private data class TutorialQuest(
    val badge: String,
    val questTitle: String,
    val description: String,
    val proTip: String,
    val targetTab: AppTab
)

private val V3_QUESTS = listOf(
    TutorialQuest(
        badge = "🥔✨",
        questTitle = "Welcome to Small Potato 3.0!",
        description = "Your zero-friction Kaizen life companion just leveled up. You don't have to build complicated Notion pages—just talk or tap.",
        proTip = "You can turn this guide ON/OFF anytime in Settings.",
        targetTab = AppTab.CHAT
    ),
    TutorialQuest(
        badge = "💬🎤",
        questTitle = "Quest 1: ChatGPT-Style Friend + Switch Modes",
        description = "Use the top-left drawer for All-in-One Friend, Pure Free Chat, Daily Planning, or David Goggins Lockdown. Voice-type with pauses or scan notebook photos!",
        proTip = "Use All-in-One Friend when you want free talking that always sees your daily tasks.",
        targetTab = AppTab.CHAT
    ),
    TutorialQuest(
        badge = "⭐⌨️",
        questTitle = "Quest 2: 1 Highlight & Keyboard Suggestions",
        description = "Focus on ONE Daily Highlight so big lists never freeze you. Right below it, tap Gboard-style chips to add Daily Routines, 7-day Exam Sprints, or 5m Rescue steps when tired!",
        proTip = "Zero API tokens are used to show or tap predictive daily chips.",
        targetTab = AppTab.TASKS
    ),
    TutorialQuest(
        badge = "🅿️🌙",
        questTitle = "Quest 3: Brain Park + Flexible Shelves",
        description = "Distracted mid-drawing by random ideas or things to buy? Tap 'Park' to dump thoughts in 3 seconds (0 tokens!). At night, tap 'Organize' to auto-sort everything onto your custom shelves.",
        proTip = "Quiet Shelves tuck future/curiosity clutter away from Today automatically.",
        targetTab = AppTab.TASKS
    ),
    TutorialQuest(
        badge = "🤖🫧",
        questTitle = "Quest 4: Your Floating Corner AI Bubble",
        description = "Tap the potato sparkle bubble in the bottom corner anytime to voice-command your shelves: 'Make a Sketching shelf', 'Delete Wishlist', or 'Add Physics 2h daily for 7 days'.",
        proTip = "You can choose Auto-Apply Sort or 1-Tap Review Card in Settings.",
        targetTab = AppTab.TASKS
    ),
    TutorialQuest(
        badge = "🪞⚡",
        questTitle = "Quest 5: Private Brain #2 + Eco Token Saver",
        description = "Eco Token Saver disables hidden Gemini thinking tokens and cuts prompt bloat. Meanwhile, Private Brain #2 studies ONLY timing & friction habits (never private chats) so you can copy your Pattern Report anytime!",
        proTip = "You're ready! Tap Finish to start using Small Potato 3.0.",
        targetTab = AppTab.SETTINGS
    )
)

@Composable
fun TutorialOverlay(
    onSwitchTab: (AppTab) -> Unit,
    onFinish: () -> Unit
) {
    var stepIndex by remember { mutableIntStateOf(0) }
    val reducedMotion = rememberReducedMotion()
    val quest = V3_QUESTS[stepIndex]

    LaunchedEffect(stepIndex) {
        onSwitchTab(quest.targetTab)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.62f))
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(
                            text = "GUIDE • ${stepIndex + 1} / ${V3_QUESTS.size}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    TextButton(onClick = onFinish) {
                        Text("Skip Guide")
                    }
                }

                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (stepIndex + 1).toFloat() / V3_QUESTS.size.toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
                Spacer(Modifier.height(16.dp))

                AnimatedContent(
                    targetState = quest,
                    transitionSpec = {
                        val dur = if (reducedMotion) 0 else PotatoMotion.DURATION_FAST
                        fadeIn(tween(dur, easing = PotatoMotion.EaseOut)).togetherWith(fadeOut(tween(dur)))
                    },
                    label = "tutorial_step"
                ) { q ->
                    Column {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(q.badge, fontSize = 24.sp)
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = q.questTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = q.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "💡 Tip: ${q.proTip}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (stepIndex > 0) {
                        OutlinedButton(onClick = { stepIndex -= 1 }) {
                            Text("Back")
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    Button(
                        onClick = {
                            if (stepIndex < V3_QUESTS.lastIndex) {
                                stepIndex += 1
                            } else {
                                onFinish()
                            }
                        }
                    ) {
                        Text(
                            if (stepIndex == V3_QUESTS.lastIndex) "Finish ✓" else "Next Quest →",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
