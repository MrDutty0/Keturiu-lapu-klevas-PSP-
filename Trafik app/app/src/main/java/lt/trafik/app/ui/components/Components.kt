@file:OptIn(ExperimentalLayoutApi::class)

package lt.trafik.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import lt.trafik.app.R
import lt.trafik.app.ui.theme.Ink

/** Black rounded line-number chip ("3G"). */
@Composable
fun LineChip(number: String, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Ink).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(number, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
    }
}

/** Text status tag. Status is NEVER shown by colour alone (spec 4.3.3). */
@Composable
fun StatusTag(text: String, modifier: Modifier = Modifier, filled: Boolean = false) {
    val shape = RoundedCornerShape(6.dp)
    val deco = if (filled) Modifier.background(Ink, shape) else Modifier.border(1.5.dp, Ink, shape)
    Text(
        text, modifier = modifier.then(deco).padding(horizontal = 8.dp, vertical = 3.dp),
        color = if (filled) Color.White else Ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium,
    )
}

/** LIVE or SCHEDULED. */
@Composable
fun LiveTag(isRealtime: Boolean, modifier: Modifier = Modifier) =
    StatusTag(stringResource(if (isRealtime) R.string.tag_live else R.string.tag_scheduled), modifier)

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)

/** The single accent-coloured action of a screen. Grows with text size (min height, not fixed). */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    Button(onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled, shape = CircleShape) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    OutlinedButton(
        onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink),
    ) { Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }

@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    TextButton(onClick, modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = Ink)) {
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
    }

@Composable
fun ScreenTopBar(
    modifier: Modifier = Modifier,
    title: String? = null,
    onBack: (() -> Unit)? = null,
    closeIcon: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack) {
            if (closeIcon) Icon(Icons.Default.Close, stringResource(R.string.close))
            else Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
        }
        if (title != null) Text(
            title, Modifier.weight(1f).padding(start = if (onBack == null) 16.dp else 4.dp),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
        ) else Spacer(Modifier.weight(1f))
        actions()
    }
}

@Composable
fun InfoBanner(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp)) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        if (action != null) { Spacer(Modifier.height(8.dp)); action() }
    }
}

@Composable
fun CenteredMessage(title: String, body: String? = null, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (body != null) Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) action()
    }
}

@Composable
fun LoadingBox(label: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(color = Ink)
        if (label != null) Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun FavouriteStar(isFavourite: Boolean, onToggle: () -> Unit) =
    IconButton(onToggle) {
        Icon(
            if (isFavourite) Icons.Filled.Star else Icons.Filled.StarBorder,
            stringResource(if (isFavourite) R.string.fav_remove else R.string.fav_add),
        )
    }

/** Full-screen column that respects status bar, nav bar and keyboard (edge-to-edge). */
@Composable
fun ScreenColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding(), content = content)
