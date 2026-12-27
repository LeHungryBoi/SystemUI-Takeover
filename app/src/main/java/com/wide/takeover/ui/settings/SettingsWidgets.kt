package com.wide.takeover.ui.settings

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun StatusBadge(text: String, color: androidx.compose.ui.graphics.Color, bg: androidx.compose.ui.graphics.Color) {
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(50))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(text = text, color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SettingSpecCard(
    spec: SettingSpec,
    value: String,
    onChange: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .background(TakeoverColors.Card, RoundedCornerShape(14.dp))
            .border(1.dp, TakeoverColors.Line, RoundedCornerShape(14.dp))
            .padding(15.dp),
    ) {
        val badge: @Composable () -> Unit = {
            if (spec.backendImplemented) {
                StatusBadge("已接入后端", TakeoverColors.Ok, TakeoverColors.OkSoft)
            } else {
                StatusBadge("契约预览·待接入后端", TakeoverColors.Warn, TakeoverColors.WarnSoft)
            }
        }

        when (spec.type) {
            SettingType.SWITCH -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(spec.title, color = TakeoverColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(4.dp))
                        badge()
                        Text(spec.desc, color = TakeoverColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = value == "true",
                        onCheckedChange = { onChange(it.toString()) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TakeoverColors.Bg,
                            checkedTrackColor = TakeoverColors.Accent,
                            uncheckedThumbColor = TakeoverColors.TextMuted,
                            uncheckedTrackColor = TakeoverColors.CardElevated,
                        ),
                    )
                }
            }
            SettingType.SLIDER -> {
                val current = value.toIntOrNull() ?: spec.defaultValue.toIntOrNull() ?: spec.min
                val stepsCount = ((spec.max - spec.min) / spec.step - 1).coerceAtLeast(0)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(spec.title, color = TakeoverColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("$current${spec.unit}", color = TakeoverColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(spec.desc, color = TakeoverColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                Slider(
                    value = current.toFloat(),
                    onValueChange = { v ->
                        val snapped = ((v - spec.min) / spec.step).toInt() * spec.step + spec.min
                        onChange(snapped.coerceIn(spec.min, spec.max).toString())
                    },
                    valueRange = spec.min.toFloat()..spec.max.toFloat(),
                    steps = stepsCount,
                    colors = SliderDefaults.colors(
                        thumbColor = TakeoverColors.Accent,
                        activeTrackColor = TakeoverColors.Accent,
                        inactiveTrackColor = TakeoverColors.LineStrong,
                    ),
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${spec.min}${spec.unit}", color = TakeoverColors.TextMuted, fontSize = 10.sp)
                    Text("默认 ${spec.defaultValue}${spec.unit}", color = TakeoverColors.TextMuted, fontSize = 10.sp)
                    Text("${spec.max}${spec.unit}", color = TakeoverColors.TextMuted, fontSize = 10.sp)
                }
            }
            SettingType.CHOICE -> {
                Text(spec.title, color = TakeoverColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(spec.desc, color = TakeoverColors.TextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    spec.options.forEach { opt ->
                        val selected = value == opt.value
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .background(
                                    if (selected) TakeoverColors.AccentSoft else TakeoverColors.Panel,
                                    RoundedCornerShape(50),
                                )
                                .border(
                                    1.dp,
                                    if (selected) TakeoverColors.Accent else TakeoverColors.LineStrong,
                                    RoundedCornerShape(50),
                                )
                                .clickable { onChange(opt.value) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = opt.label,
                                color = if (selected) TakeoverColors.Accent else TakeoverColors.TextSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (spec.type != SettingType.SWITCH) { badge(); Spacer(Modifier.width(8.dp)) }
            Text("config.${spec.key}", color = TakeoverColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
fun SettingsLinkRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(TakeoverColors.Card, RoundedCornerShape(14.dp))
            .border(1.dp, TakeoverColors.Line, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = TakeoverColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TakeoverColors.TextMuted, fontSize = 11.5.sp, modifier = Modifier.padding(top = 3.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text("›", color = TakeoverColors.Accent, fontSize = 22.sp, fontWeight = FontWeight.Medium)
    }
}
