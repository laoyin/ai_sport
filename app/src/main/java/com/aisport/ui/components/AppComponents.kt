package com.aisport.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PrimaryActionButton(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color(0xFF156D64),
            contentColor = Color.White,
            disabledContainerColor = Color(0xFFBFD7D2),
            disabledContentColor = Color.White.copy(alpha = 0.72f)
        )
    ) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SecondaryActionButton(label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier, shape = RoundedCornerShape(20.dp)) {
        Text(label, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ModeChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Color(0xFF0F172A) else Color(0xFFF1F5F9),
            contentColor = if (selected) Color.White else Color(0xFF475569)
        )
    ) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
    }
}

@Composable
fun ProductSectionHeading(eyebrow: String, title: String, body: String) {
    Column(
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, end = 4.dp, bottom = 0.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(eyebrow, color = Color(0xFF0F766E), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
        Text(title, color = Color(0xFF111827), fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 31.sp)
        Text(body, color = Color(0xFF64748B), fontSize = 14.sp, lineHeight = 20.sp)
    }
}

@Composable
fun PrivacyBadge() {
    Card(shape = RoundedCornerShape(99.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F5EF))) {
        Text(
            "ON-DEVICE AI · PRIVATE",
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            color = Color(0xFF0F766E),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
fun CoachGradientCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier = modifier, shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color(0xFF135C54), Color(0xFF0F2E3D))), RoundedCornerShape(28.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) { content() }
    }
}
