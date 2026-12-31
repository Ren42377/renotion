package app.renotion.ui.onboarding

import app.renotion.engine.EngineThread
import app.renotion.export.sizeLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.renotion.R
import app.renotion.export.Codec
import app.renotion.i18n.AppLanguage
import app.renotion.i18n.applyLanguage
import app.renotion.i18n.currentLanguage
import app.renotion.library.AppSettings
import app.renotion.platform.BackHandler
import app.renotion.platform.DialogStatusBarIcons
import app.renotion.platform.LocalContext
import app.renotion.platform.sheetDialogProperties
import app.renotion.ui.adaptive.AdaptiveSpace
import app.renotion.ui.adaptive.LocalAdaptiveSpace
import app.renotion.ui.adaptive.WideFrom
import app.renotion.ui.editor.PanelIcons
import app.renotion.ui.editor.PhoneScreen
import app.renotion.ui.home.HomeIcons
import app.renotion.ui.home.TitleBar
import app.renotion.ui.theme.Am
import app.renotion.ui.theme.enterFade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import androidx.compose.foundation.layout.aspectRatio

const val ONBOARDING_LANGUAGE_CHOSEN = 1
const val ONBOARDING_DONE = 2

enum class OnboardingStep { Language, Check }

data class FirstRun(val step: OnboardingStep) {
    companion object {
        fun start(stored: Int): OnboardingStep? = when {
            stored >= ONBOARDING_DONE -> null
            stored >= ONBOARDING_LANGUAGE_CHOSEN -> OnboardingStep.Check
            else -> OnboardingStep.Language
        }

        fun of(settings: AppSettings, forced: String?): FirstRun? {
            if (forced != null) settings.onboarding = when (forced) {
                "done" -> ONBOARDING_DONE
                "check" -> ONBOARDING_LANGUAGE_CHOSEN
                else -> 0
            }
            return start(settings.onboarding)?.let(::FirstRun)
        }
    }
}

@Composable
fun Onboarding(settings: AppSettings, first: FirstRun, engine: () -> EngineThread, includeCheck: Boolean = true, onDone: () -> Unit) {
    val context = LocalContext.current
    var step by rememberSaveable { mutableStateOf(first.step) }
    BackHandler(step == OnboardingStep.Check) { step = OnboardingStep.Language }
    BoxWithConstraints(Modifier.fillMaxSize().background(Am.HomeBg).systemBarsPadding(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth > maxHeight && maxWidth >= WideFrom
        val width = minOf(maxWidth, if (wide) 1100.dp else 560.dp)
        val height = maxHeight
        Box(Modifier.width(width).fillMaxSize()) {
            CompositionLocalProvider(LocalAdaptiveSpace provides if (wide) AdaptiveSpace(width, height) else null) {
                when (step) {
                    OnboardingStep.Language -> LanguageStep { language ->
                        settings.onboarding = if (includeCheck) ONBOARDING_LANGUAGE_CHOSEN else ONBOARDING_DONE
                        if (includeCheck) step = OnboardingStep.Check else onDone()
                        applyLanguage(context, language)
                    }
                    OnboardingStep.Check -> CheckStep(settings, engine) {
                        settings.onboarding = ONBOARDING_DONE
                        onDone()
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageStep(onContinue: (AppLanguage) -> Unit) {
    val context = LocalContext.current
    val top = remember { currentLanguage(context) }
    var chosen by rememberSaveable { mutableStateOf(top) }
    Column(Modifier.fillMaxSize().enterFade()) {
        Heading(stringResource(R.string.onboarding_language_title))
        LanguageList(top, chosen, Modifier.weight(1f)) { chosen = it }
        Footer {
            Text(
                stringResource(R.string.onboarding_language_later), Modifier.fillMaxWidth().padding(bottom = 10.dp),
                color = Am.HomeMid, fontSize = 13.sp, textAlign = TextAlign.Center,
            )
            FilledButton(stringResource(R.string.action_continue), enabled = true) { onContinue(chosen) }
        }
    }
}

@Composable
private fun CheckStep(settings: AppSettings, engine: () -> EngineThread, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<PhoneCheckResult?>(null) }
    var failed by remember { mutableStateOf(false) }
    val finished = result != null || failed
    val running = job != null && !finished
    fun run() {
        job = scope.launch {
            try {
                result = runPhoneCheck(context.applicationContext, engine()) { progress = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
            }
        }
    }
    fun skip() { job?.cancel(); onDone() }
    val main: @Composable () -> Unit = {
        Heading(stringResource(R.string.onboarding_check_title))
        Text(
            stringResource(R.string.onboarding_check_body), Modifier.padding(horizontal = 20.dp),
            color = Am.HomeInk, fontSize = 15.sp, lineHeight = 21.sp,
        )
        Spacer(Modifier.height(20.dp))
        Results(result, running) { progress }
        if (failed) Text(
            stringResource(R.string.onboarding_check_failed), Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
            color = Am.HomeInk, fontSize = 14.sp, lineHeight = 20.sp,
        )
        Spacer(Modifier.height(16.dp))
    }
    val actions: @Composable () -> Unit = {
        Footer {
            val runLabel = stringResource(if (running) R.string.onboarding_check_running else R.string.onboarding_check_run)
            val skipLabel = stringResource(R.string.action_skip)
            if (finished) FilledButton(stringResource(R.string.action_continue), enabled = true, onClick = onDone)
            else FilledButton(runLabel, enabled = !running, onClick = ::run)
            Spacer(Modifier.height(6.dp))
            PlainButton(skipLabel, visible = !finished, onClick = ::skip)
        }
    }
    if (LocalAdaptiveSpace.current?.wide == true) {
        Row(Modifier.fillMaxSize().enterFade()) {
            Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState())) { main() }
            Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) { actions() }
        }
    } else Column(Modifier.fillMaxSize().enterFade()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { main() }
        actions()
    }
}

@Composable
private fun Results(result: PhoneCheckResult?, running: Boolean, progress: () -> Float) {
    Card {
        LinearProgressIndicator(
            progress, Modifier.fillMaxWidth().padding(bottom = 8.dp).alpha(if (running) 1f else 0f), color = Am.Navy, trackColor = Am.HomeLine,
        )
        Label(stringResource(R.string.onboarding_check_formats))
        for (format in result?.formats ?: Codec.entries.filter { it != Codec.ProRes }.map { FormatSupport(it.label, 0, false) }) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(format.name, Modifier.weight(1f), color = Am.HomeInk, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    when {
                        result == null -> UNKNOWN
                        format.maxShortSide <= 0 -> stringResource(R.string.onboarding_check_unsupported)
                        format.hardware -> stringResource(R.string.onboarding_check_up_to_hardware, sizeLabel(format.maxShortSide))
                        else -> stringResource(R.string.onboarding_check_up_to_software, sizeLabel(format.maxShortSide))
                    },
                    color = if (format.maxShortSide > 0) Am.HomeInk else Am.HomeMid, fontSize = 14.sp, textAlign = TextAlign.End,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Label(stringResource(R.string.onboarding_check_speed))
        val (word, note) = when (result?.speed) {
            null -> null to null
            PhoneSpeed.Fast -> R.string.onboarding_speed_fast to R.string.onboarding_speed_fast_note
            PhoneSpeed.Good -> R.string.onboarding_speed_good to
                if (result.formats.any { it.maxShortSide >= 2160 }) R.string.onboarding_speed_good_note else R.string.onboarding_speed_good_note_hd
            PhoneSpeed.Basic -> R.string.onboarding_speed_basic to R.string.onboarding_speed_basic_note
        }
        Text(word?.let { stringResource(it) } ?: UNKNOWN, color = if (word != null) Am.Navy else Am.HomeMid, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (note != null) Text(stringResource(note), Modifier.padding(top = 2.dp), color = Am.HomeInk, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

private const val UNKNOWN = "\u2013"

@Composable
fun LanguageDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val current = remember { currentLanguage(context) }
    Dialog(onClose, sheetDialogProperties()) {
        PhoneScreen {
            DialogStatusBarIcons(darkIcons = Am.Card.luminance() > 0.5f)
            Column(Modifier.fillMaxSize().background(Am.SheetBg).navigationBarsPadding()) {
                TitleBar(stringResource(R.string.settings_language), HomeIcons.Close, stringResource(R.string.action_close), onClose)
                LanguageList(current, current, Modifier.weight(1f)) { language ->
                    onClose()
                    if (language != current) applyLanguage(context, language)
                }
            }
        }
    }
}

@Composable
private fun LanguageList(top: AppLanguage, chosen: AppLanguage, modifier: Modifier, onPick: (AppLanguage) -> Unit) {
    val ui = LocalConfiguration.current.locales[0] ?: Locale.ENGLISH
    val order = remember(top) { AppLanguage.suggestedOrder(top) }
    val columns = app.renotion.ui.adaptive.LocalAdaptiveSpace.current?.columns ?: 1
    if (columns > 1) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            androidx.compose.foundation.lazy.grid.GridCells.Fixed(columns), modifier.fillMaxWidth().selectableGroup(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = top.tag, span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { LanguageRow(top, top == chosen, ui) { onPick(top) } }
            item(key = "others", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(R.string.onboarding_language_others), Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp),
                    color = Am.HomeMid, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                )
            }
            items(order.drop(1).size, key = { order.drop(1)[it].tag }) { i -> order.drop(1)[i].let { language -> LanguageRow(language, language == chosen, ui) { onPick(language) } } }
        }
        return
    }
    LazyColumn(
        modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = top.tag) { LanguageRow(top, top == chosen, ui) { onPick(top) } }
        item(key = "others") {
            Text(
                stringResource(R.string.onboarding_language_others), Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp),
                color = Am.HomeMid, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
        }
        items(order.drop(1), key = { it.tag }) { language -> LanguageRow(language, language == chosen, ui) { onPick(language) } }
    }
}

@Composable
private fun LanguageRow(language: AppLanguage, chosen: Boolean, ui: Locale, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val local = remember(language, ui) { Locale.forLanguageTag(when (language.tag) { "zh-TW" -> "zh-Hant"; "zh-CN" -> "zh-Hans"; else -> language.tag }).getDisplayName(ui).replaceFirstChar { it.titlecase(ui) } }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 62.dp).clip(shape).background(Am.Card)
            .border(2.dp, if (chosen) Am.Navy else Color.Transparent, shape)
            .selectable(chosen, role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(language.nativeName, color = Am.HomeInk, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            if (!local.equals(language.nativeName, ignoreCase = true)) Text(local, color = Am.HomeMid, fontSize = 13.sp, maxLines = 1)
        }
        Box(Modifier.size(24.dp)) { if (chosen) Icon(PanelIcons.Check, null, Modifier.size(24.dp), tint = Am.Navy) }
    }
}

@Composable
private fun Heading(text: String) = Text(
    text, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 10.dp),
    color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineMedium,
)

@Composable
private fun Label(text: String) = Text(text, Modifier.padding(bottom = 4.dp), color = Am.HomeMid, fontSize = 13.sp, fontWeight = FontWeight.Medium)

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp)) { content() }
}

@Composable
private fun Footer(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) { content() }
}

@Composable
private fun FilledButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = MaterialTheme.shapes.medium,
    ) { Text(label, textAlign = TextAlign.Center) }
}

@Composable
private fun PlainButton(label: String, visible: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    if (!visible) return
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(label, textAlign = TextAlign.Center)
    }
}
