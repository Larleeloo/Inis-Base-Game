package com.larson.inis_base_game.ui.game

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.larson.inis.core.data.CardDefs
import com.larson.inis.core.model.CardDef
import com.larson.inis.core.model.CardId
import com.larson.inis.core.model.CardType
import com.larson.inis.core.model.PlayerColor
import com.larson.inis.core.model.TileType

// ------------------------------------------------------------------- Palette

fun playerColor(color: PlayerColor): Color = when (color) {
    PlayerColor.GREEN -> Color(0xFF2E7D32)
    PlayerColor.BLUE -> Color(0xFF1565C0)
    PlayerColor.ORANGE -> Color(0xFFEF6C00)
    PlayerColor.WHITE -> Color(0xFFECEFF1)
}

fun playerTextColor(color: PlayerColor): Color =
    if (color == PlayerColor.WHITE) Color(0xFF37474F) else Color.White

fun cardTypeColor(type: CardType): Color = when (type) {
    CardType.ACTION -> Color(0xFF2E7D5B)
    CardType.ADVANTAGE -> Color(0xFF456990)
    CardType.EPIC -> Color(0xFF8E3B65)
}

fun tileColor(tile: TileType): Color = Color(tile.colorArgb)

// -------------------------------------------------------------- Asset lookup

/**
 * Where game art is expected inside app/src/main/assets/game_assets/.
 * Missing files simply fall back to the colored placeholder composables.
 */
object AssetPaths {
    fun card(def: CardDef): String = when (def.type) {
        CardType.ACTION -> "cards/action/${def.id}.png"
        CardType.ADVANTAGE -> "cards/advantage/${def.tile!!.assetId}.png"
        CardType.EPIC -> "cards/epic/${def.id.removePrefix("epic_")}.png"
    }

    fun cardBack(type: CardType): String =
        "cards/backs/${type.name.lowercase()}.png"

    fun tile(tile: TileType): String = "tiles/${tile.assetId}.png"

    fun clan(color: PlayerColor): String = "clans/${color.name.lowercase()}.png"

    fun token(name: String): String = "tokens/$name.png"
}

/** Renders the asset at game_assets/[path] if it exists, else [fallback]. */
@Composable
fun AssetOrFallback(
    path: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    fallback: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val bitmap = remember(path) {
        runCatching {
            context.assets.open("game_assets/$path").use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale,
        )
    } else {
        fallback()
    }
}

// ------------------------------------------------------------------ CardView

/** A card: real art when available, otherwise a colored text placeholder. */
@Composable
fun CardView(
    cardId: CardId,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    compact: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val def = CardDefs[cardId]
    val shape = RoundedCornerShape(10.dp)
    var m = modifier
        .clip(shape)
        .border(
            width = if (selected) 3.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else Color(0x33000000),
            shape = shape,
        )
    if (onClick != null) m = m.clickable { onClick() }

    Box(m) {
        AssetOrFallback(
            path = AssetPaths.card(def),
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        ) {
            CardFallback(def, compact)
        }
    }
}

@Composable
private fun CardFallback(def: CardDef, compact: Boolean) {
    val base = cardTypeColor(def.type)
    val accent = def.tile?.let { tileColor(it) } ?: base
    Column(
        Modifier
            .fillMaxSize()
            .background(base.copy(alpha = 0.92f))
            .padding(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (def.hasSeason) TimingDot("S", Color(0xFFFFD54F))
            if (def.hasTriskel) TimingDot("T", Color(0xFF80DEEA))
            if (def.mayClash) TimingDot("!", Color(0xFFE57373))
            if (def.fourPlayerOnly) TimingDot("4", Color(0xFFB0BEC5))
        }
        Text(
            def.name,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 11.sp else 13.sp,
            lineHeight = if (compact) 12.sp else 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (def.tile != null) {
            Box(
                Modifier
                    .padding(vertical = 2.dp)
                    .height(4.dp)
                    .width(36.dp)
                    .background(accent, RoundedCornerShape(2.dp)),
            )
        }
        if (!compact) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                def.seasonText?.let {
                    Text(it, color = Color.White, fontSize = 9.sp, lineHeight = 11.sp)
                }
                def.triskelTrigger?.let {
                    Text(
                        "⟳ $it:",
                        color = Color(0xFFB2EBF2),
                        fontSize = 9.sp,
                        lineHeight = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                def.triskelText?.let {
                    Text(it, color = Color.White, fontSize = 9.sp, lineHeight = 11.sp)
                }
            }
        }
    }
}

/** A face-down card: real back art when available, else the card type's color. */
@Composable
fun CardBackView(type: CardType, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .border(1.dp, Color(0x33000000), shape),
    ) {
        AssetOrFallback(
            path = AssetPaths.cardBack(type),
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(cardTypeColor(type)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when (type) {
                        CardType.ACTION -> "Action"
                        CardType.ADVANTAGE -> "Advan-\ntage"
                        CardType.EPIC -> "Epic\nTale"
                    },
                    color = Color.White,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Full details of one card: the rendered card plus its printed effect text. */
@Composable
fun CardDetailsDialog(cardId: CardId, onClose: () -> Unit) {
    val def = CardDefs[cardId]
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text(def.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row {
                    CardView(
                        cardId = cardId,
                        modifier = Modifier
                            .width(110.dp)
                            .height(158.dp),
                    )
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(
                            when (def.type) {
                                CardType.ACTION -> "Action card"
                                CardType.ADVANTAGE -> "Advantage card"
                                CardType.EPIC -> "Epic Tale card"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = cardTypeColor(def.type),
                        )
                        if (def.mayClash) Text("May initiate a clash", fontSize = 11.sp)
                        if (def.fourPlayerOnly) Text("4-player games only", fontSize = 11.sp)
                    }
                }
                def.seasonText?.let {
                    Text(
                        "Season effect",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    Text(it, fontSize = 13.sp)
                }
                def.triskelTrigger?.let {
                    Text(
                        "Triskel — $it:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                def.triskelText?.let { Text(it, fontSize = 13.sp) }
            }
        },
    )
}

@Composable
private fun TimingDot(label: String, color: Color) {
    Box(
        Modifier
            .padding(end = 3.dp)
            .size(14.dp)
            .background(color, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xE6000000))
    }
}

// -------------------------------------------------------------- Small pieces

/** A tappable chip used for territory / player / option choices. */
@Composable
fun ChoiceChip(
    label: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    textColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.primary else color)
            .border(1.dp, Color(0x22000000), shape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else textColor,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** Simple - value + stepper row. */
@Composable
fun Stepper(value: Int, min: Int, max: Int, onChange: (Int) -> Unit, label: String = "") {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (label.isNotEmpty()) {
            Text(label, fontSize = 13.sp, modifier = Modifier.padding(end = 8.dp))
        }
        ChoiceChip("−", enabled = value > min, onClick = { if (value > min) onChange(value - 1) })
        Text(
            "$value",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        ChoiceChip("+", enabled = value < max, onClick = { if (value < max) onChange(value + 1) })
    }
}
