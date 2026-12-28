package io.github.ozkanceng.yansit.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ozkanceng.yansit.R
import io.github.ozkanceng.yansit.ui.theme.BrandAmber

/** İki sütunlu yerleşime geçilen genişlik (Material "expanded" sınırı). */
val WideLayoutWidth = 840.dp

/** Alt ekranların ortak çerçevesi: geri oklu üst çubuk ve kaydırılabilir, ortalanmış içerik sütunu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(
    title: String,
    onBack: () -> Unit,
    maxContentWidth: Dp = 640.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = maxContentWidth).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
    }
}

/** Başlıklı bilgi kartı; ikon yalnız süsleyicidir, anlamı başlık taşır. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = CardDefaults.outlinedCardBorder(),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (icon != null) IconBadge(icon)
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
            }
            content()
        }
    }
}

/** Yuvarlak zeminli küçük ikon. */
@Composable
fun IconBadge(icon: ImageVector) {
    Box(
        Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** Numaralı adım listesi. */
@Composable
fun StepList(@StringRes steps: List<Int>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        steps.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${index + 1}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
                Text(
                    stringResource(step),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).padding(top = 2.dp),
                )
            }
        }
    }
}

/** Sırası önemli olmayan maddeler. */
@Composable
fun CheckList(@StringRes items: List<Int>, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (item in items) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(24.dp),
                )
                Text(stringResource(item), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Dokunulabilir tek satırlık kart: ikon, başlık, isteğe bağlı açıklama, rozet ve ileri oku. */
@Composable
fun NavigationCard(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: (@Composable () -> Unit)? = null,
) {
    Card(
        onClick = onClick,
        modifier = modifier.heightIn(min = 72.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = CardDefaults.outlinedCardBorder(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconBadge(icon)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (badge != null) badge()
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Decorative: the drawing on a tablet appears, larger, on the board. `MirrorPicture` in the iOS app is the same. */
@Composable
fun MirrorIllustration(modifier: Modifier = Modifier) {
    val line = MaterialTheme.colorScheme.primary
    val tabletFill = MaterialTheme.colorScheme.primaryContainer
    val boardFill = MaterialTheme.colorScheme.surfaceContainerLowest
    Canvas(modifier.aspectRatio(PICTURE_WIDTH / PICTURE_HEIGHT).clearAndSetSemantics { }) {
        scale(size.width / PICTURE_WIDTH, pivot = Offset.Zero) {
            // Board on its stand.
            device(Offset(180f, 6f), Size(190f, 130f), 14f, boardFill, line, 8f)
            drawing(Offset(225f, 36f), 1.15f, line)
            drawLine(line, Offset(275f, 140f), Offset(275f, 168f), 8f, StrokeCap.Round)
            drawLine(line, Offset(235f, 170f), Offset(315f, 170f), 8f, StrokeCap.Round)
            // Tablet.
            device(Offset(5f, 68f), Size(104f, 76f), 12f, tabletFill, line, 7f)
            drawing(Offset(30f, 86f), 0.62f, line)
            // Radio waves on their way to the board.
            for (radius in listOf(22f, 44f)) {
                drawArc(
                    color = BrandAmber,
                    startAngle = -44f,
                    sweepAngle = 88f,
                    useCenter = false,
                    topLeft = Offset(109f - radius, 106f - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(7f, cap = StrokeCap.Round),
                )
            }
        }
    }
}

private const val PICTURE_WIDTH = 380f
private const val PICTURE_HEIGHT = 176f

private fun DrawScope.device(topLeft: Offset, size: Size, radius: Float, fill: Color, line: Color, width: Float) {
    drawRoundRect(fill, topLeft, size, CornerRadius(radius))
    drawRoundRect(line, topLeft, size, CornerRadius(radius), style = Stroke(width))
}

/** What the teacher drew: a rising line, underlined. */
private fun DrawScope.drawing(topLeft: Offset, scale: Float, line: Color) {
    val rise = Path().apply {
        moveTo(0f, 44f)
        lineTo(26f, 20f)
        lineTo(48f, 32f)
        lineTo(84f, 0f)
    }
    withTransform({
        translate(topLeft.x, topLeft.y)
        scale(scale, scale, Offset.Zero)
    }) {
        drawPath(rise, line, style = Stroke(7f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(BrandAmber, Offset(0f, 62f), Offset(50f, 62f), 7f, StrokeCap.Round)
    }
}
