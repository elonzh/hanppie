package cn.elonzh.hanppie.ui.chat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.ui.code.rememberPythonHighlight
import cn.elonzh.hanppie.ui.design.HanppieTheme
import com.mikepenz.markdown.compose.LocalMarkdownColors
import com.mikepenz.markdown.compose.LocalMarkdownDimens
import com.mikepenz.markdown.compose.LocalMarkdownPadding
import com.mikepenz.markdown.compose.Markdown
import com.mikepenz.markdown.compose.components.MarkdownComponent
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBackground
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.compose.elements.MarkdownHighlightedCode
import com.mikepenz.markdown.compose.elements.MarkdownTable
import com.mikepenz.markdown.compose.elements.MarkdownTableHeader
import com.mikepenz.markdown.compose.elements.MarkdownTableRow
import com.mikepenz.markdown.compose.elements.highlightedCodeBlock
import com.mikepenz.markdown.compose.elements.material.MarkdownBasicText
import com.mikepenz.markdown.model.DefaultMarkdownColors
import com.mikepenz.markdown.model.DefaultMarkdownTypography
import com.mikepenz.markdown.model.NoOpImageTransformerImpl
import com.mikepenz.markdown.model.State
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState
import com.mikepenz.markdown.model.rememberStreamingMarkdownState
import org.intellij.markdown.ast.getTextInNode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ChatMarkdown(content: String, modifier: Modifier = Modifier, liveStreamKey: Any? = null) {
    val originalStream = remember { liveStreamKey }
    val state = if (liveStreamKey == null) rememberMarkdownState(content) else null
    val parsed = state?.state?.collectAsState()?.value
    // Keep the final streaming layout visible until its static parse is ready.
    if (liveStreamKey != null || (originalStream != null && parsed is State.Loading)) {
        StreamingReply(content, requireNotNull(liveStreamKey ?: originalStream), modifier)
        return
    }
    val density = LocalDensity.current
    var measuredHeight by rememberSaveable(content, density.density, density.fontScale) { mutableIntStateOf(0) }
    // Lazy recycling recreates the asynchronous parser. Keep the previous geometry until
    // parsing completes, including when restoring a partially scrolled message after navigation.
    val minimumHeight = if (parsed is State.Loading) with(density) { measuredHeight.toDp() } else 0.dp
    SelectionContainer {
        Markdown(markdownState = requireNotNull(state), modifier = modifier.heightIn(min = minimumHeight).onSizeChanged {
            if (parsed is State.Success) measuredHeight = it.height
        },
            // Never auto-fetch untrusted LLM-generated image URLs over the network.
            imageTransformer = NoOpImageTransformerImpl(), components = chatComponents, padding = chatPadding(),
            typography = chatTypography(), colors = chatColors())
    }
}

/** One composition per reply; the agent exposes cumulative text, the renderer consumes only its suffix. */
@Composable
internal fun StreamingReply(content: String, streamKey: Any, modifier: Modifier = Modifier) = key(streamKey) {
    var generation by remember { mutableIntStateOf(0) }
    key(generation) {
        val state = rememberStreamingMarkdownState()
        LaunchedEffect(state, content) {
            if (!content.startsWith(state.content)) {
                generation++
            } else if (content.length > state.content.length) {
                state.append(content.substring(state.content.length))
            }
        }
        SelectionContainer {
            Markdown(streamingMarkdownState = state, modifier = modifier.fillMaxWidth(),
                imageTransformer = NoOpImageTransformerImpl(), components = chatComponents, padding = chatPadding(),
                typography = chatTypography(), colors = chatColors())
        }
    }
}

private fun spacedHeading(heading: MarkdownComponent): MarkdownComponent = { model ->
    Box(Modifier.padding(top = if (model.node.startOffset == 0) 0.dp else 6.dp)) { heading(model) }
}

private val defaultComponents = markdownComponents()
private val chatComponents = markdownComponents(
    heading1 = spacedHeading(defaultComponents.heading1),
    heading2 = spacedHeading(defaultComponents.heading2),
    heading3 = spacedHeading(defaultComponents.heading3),
    heading4 = spacedHeading(defaultComponents.heading4),
    heading5 = spacedHeading(defaultComponents.heading5),
    heading6 = spacedHeading(defaultComponents.heading6),
    setextHeading1 = spacedHeading(defaultComponents.setextHeading1),
    setextHeading2 = spacedHeading(defaultComponents.setextHeading2),
    image = { model ->
        val raw = model.node.getTextInNode(model.content).toString()
        MarkdownBasicText(text = AnnotatedString(raw), style = model.typography.paragraph)
    },
    codeBlock = highlightedCodeBlock,
    codeFence = { model ->
        MarkdownCodeFence(model.content, model.node, model.typography.code) { code, language, style ->
            if (language?.lowercase() in setOf("python", "py", "python3")) {
                val highlighter = rememberPythonHighlight()
                val highlighted = remember(code, highlighter) { highlighter.filter(AnnotatedString(code)).text }
                MarkdownCodeBackground(
                    color = LocalMarkdownColors.current.codeBackground,
                    shape = RoundedCornerShape(LocalMarkdownDimens.current.codeBackgroundCornerSize),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                ) {
                    MarkdownBasicText(text = highlighted, modifier = Modifier.horizontalScroll(rememberScrollState())
                        .padding(LocalMarkdownPadding.current.codeBlock), style = style)
                }
            } else {
                MarkdownHighlightedCode(code, language, style)
            }
        }
    },
    table = { model ->
        MarkdownTable(model.content, model.node, model.typography.table,
            headerBlock = { content, node, width, style ->
                MarkdownTableHeader(content, node, width, style, maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip, verticalAlignment = Alignment.Top)
            },
            rowBlock = { content, node, width, style ->
                MarkdownTableRow(content, node, width, style, maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip, verticalAlignment = Alignment.Top)
            })
    },
)

@Composable
private fun chatTypography() = with(HanppieTheme.typography) {
    val paragraph = body.copy(lineHeight = 22.sp)
    DefaultMarkdownTypography(
        h1 = subPageTitleExpanded.copy(lineHeight = 28.sp, fontWeight = FontWeight.Bold),
        h2 = subPageTitleCompact.copy(lineHeight = 25.sp),
        h3 = sectionTitle,
        h4 = cardTitle,
        h5 = body.copy(fontWeight = FontWeight.SemiBold),
        h6 = bodySecondary.copy(fontWeight = FontWeight.SemiBold),
        text = paragraph, paragraph = paragraph, quote = paragraph,
        ordered = paragraph, bullet = paragraph, list = paragraph, table = paragraph,
        code = code,
        inlineCode = TextStyle(fontFamily = FontFamily.Monospace),
        textLink = TextLinkStyles(style = SpanStyle(color = HanppieTheme.colors.accentText,
            textDecoration = TextDecoration.Underline)),
    )
}

@Composable
private fun chatPadding() = markdownPadding(
    block = 4.dp, list = 3.dp, listItemTop = 2.dp, listItemBottom = 2.dp, listIndent = 14.dp,
    codeBlock = PaddingValues(10.dp), blockQuote = PaddingValues(start = 14.dp, end = 8.dp),
    blockQuoteText = PaddingValues(vertical = 3.dp),
)

@Composable
private fun chatColors() = with(MiuixTheme.colorScheme) {
    DefaultMarkdownColors(text = onSurface, codeBackground = surfaceContainerHigh,
        inlineCodeBackground = surfaceContainerHigh, dividerColor = dividerLine,
        tableBackground = surfaceContainer, highlightText = onPrimaryVariant,
        highlightBackground = primaryVariant)
}
