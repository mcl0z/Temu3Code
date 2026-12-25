package com.tajchert.trefoil.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tajchert.trefoil.core.model.Question
import com.tajchert.trefoil.core.model.RuntimeRequest
import com.tajchert.trefoil.ui.adaptive.focusRing
import com.tajchert.trefoil.ui.adaptive.handPointer
import kotlinx.coroutines.delay

/**
 * Pure-Compose Ask Question card aligned with T3 Code's `ComposerPendingUserInputPanel`
 * visual hierarchy and multi-step / custom-answer interactions.
 */
@Composable
internal fun AskQuestionCard(
    request: RuntimeRequest,
    enabled: Boolean,
    respond: (String, String, Map<String, List<String>>) -> Unit,
    onAnswer: ((String, Map<String, List<String>>, Map<String, String>) -> Unit)? = null,
    draft: PendingAnswerDraft = PendingAnswerDraft(),
    onDraft: ((PendingAnswerDraft) -> PendingAnswerDraft) -> Unit = {},
    stateScopeKey: String? = null,
) {
    val questions = request.questions
    if (questions.isEmpty()) return

    val c = Tf.colors
    val wide = LocalConversationLayout.current.wide
    val activeThreadId = LocalActiveThreadId.current
    val questionsSignature = remember(questions) { questions.joinToString("|") { it.id } }
    val saveKey = "${stateScopeKey.orEmpty()}:${activeThreadId.orEmpty()}:${request.id}:$questionsSignature"
    val border = if (wide && request.canApprove) {
        BorderStroke(1.5.dp, c.amber.copy(alpha = 0.45f))
    } else {
        BorderStroke(1.dp, c.line)
    }

    var selectedOptionsByQuestion by rememberSaveable(saveKey) {
        mutableStateOf<Map<String, List<String>>>(draft.selections)
    }
    var customAnswersByQuestion by rememberSaveable(saveKey) {
        val seeded = questions.mapNotNull { q -> q.initialAnswer?.takeIf { it.isNotBlank() }?.let { q.id to it } }.toMap()
        mutableStateOf(seeded + draft.custom)
    }
    var customExpandedByQuestion by rememberSaveable(saveKey) {
        mutableStateOf<Map<String, Boolean>>(emptyMap())
    }
    var questionIndex by rememberSaveable(saveKey) { mutableStateOf(0) }
    var collapsed by rememberSaveable(saveKey) { mutableStateOf(false) }
    var autoAdvanceToken by remember(saveKey) { mutableStateOf(0) }
    var lastSyncedDraft by remember(saveKey) { mutableStateOf(draft) }

    LaunchedEffect(draft, saveKey) {
        if (draft == lastSyncedDraft) return@LaunchedEffect
        lastSyncedDraft = draft
        if (draft.selections != selectedOptionsByQuestion) {
            selectedOptionsByQuestion = draft.selections
        }
        val mergedCustom = LinkedHashMap<String, String>()
        questions.forEach { q ->
            val fromDraft = draft.custom[q.id]
            if (fromDraft != null) {
                if (fromDraft.isNotEmpty()) mergedCustom[q.id] = fromDraft
            } else {
                val seeded = q.initialAnswer?.takeIf { it.isNotBlank() }
                if (seeded != null && draft.selections[q.id].isNullOrEmpty() && q.id in customAnswersByQuestion) {
                    mergedCustom[q.id] = customAnswersByQuestion[q.id].orEmpty()
                }
            }
        }
        if (mergedCustom != customAnswersByQuestion) {
            customAnswersByQuestion = mergedCustom
        }
    }

    val activeIndex = questionIndex.coerceIn(0, questions.lastIndex)
    val activeQuestion = questions[activeIndex]
    val isMultiQuestion = questions.size > 1
    val isLastQuestion = activeIndex >= questions.lastIndex

    fun usableCustomFor(question: Question): String? {
        val raw = customAnswersByQuestion[question.id].orEmpty().trim()
        if (raw.isEmpty()) return null
        val allowed = if (question.options.isEmpty()) question.allowCustomAnswer else question.acceptsCustom
        return raw.takeIf { allowed }
    }

    fun validSelectionsFor(question: Question): List<String> =
        selectedOptionsByQuestion[question.id].orEmpty().filter { it in question.options }.distinct()

    fun resolvedAnswerFor(question: Question): List<String> {
        val selected = validSelectionsFor(question)
        val custom = usableCustomFor(question)
        val customOpen = customExpandedByQuestion[question.id] == true
        return when {
            question.options.isEmpty() -> listOfNotNull(custom)
            !question.multiple -> {
                if ((customOpen || selected.isEmpty()) && custom != null) listOf(custom)
                else selected.take(1)
            }
            else -> (selected + listOfNotNull(custom)).distinct()
        }
    }

    fun isQuestionSatisfied(question: Question): Boolean {
        val selected = validSelectionsFor(question)
        val custom = usableCustomFor(question)
        val minReq = (question.minSelections ?: 1).coerceAtLeast(1)
        if (!question.required) {
            return if (question.multiple && question.minSelections != null && selected.isNotEmpty() && custom == null) {
                selected.size >= minReq
            } else {
                true
            }
        }
        if (question.options.isEmpty()) {
            return custom != null
        }
        if (question.selectionsRequired) {
            return selected.size >= minReq
        }
        if (custom != null) return true
        return if (question.multiple) {
            selected.size >= minReq
        } else {
            selected.isNotEmpty()
        }
    }

    fun submitAll() {
        if (onAnswer != null) {
            val chosen = LinkedHashMap<String, List<String>>()
            val customMap = LinkedHashMap<String, String>()
            questions.forEach { q ->
                val selected = validSelectionsFor(q)
                val custom = usableCustomFor(q)
                val customOpen = customExpandedByQuestion[q.id] == true
                when {
                    q.options.isEmpty() -> if (custom != null) customMap[q.id] = custom
                    !q.multiple -> {
                        if ((customOpen || selected.isEmpty()) && custom != null) customMap[q.id] = custom
                        else if (selected.isNotEmpty()) chosen[q.id] = selected.take(1)
                    }
                    else -> {
                        if (selected.isNotEmpty()) chosen[q.id] = selected
                        if (custom != null) customMap[q.id] = custom
                    }
                }
            }
            onAnswer(request.id, chosen, customMap)
        } else {
            val payload = questions.associate { q -> q.id to resolvedAnswerFor(q) }.filterValues { it.isNotEmpty() }
            respond(request.id, "accept", payload)
        }
    }

    fun advanceOrSubmit() {
        if (!enabled) return
        if (!isLastQuestion) {
            if (isQuestionSatisfied(activeQuestion)) {
                autoAdvanceToken = 0
                questionIndex = activeIndex + 1
            }
        } else if (questions.all(::isQuestionSatisfied)) {
            autoAdvanceToken = 0
            submitAll()
        }
    }

    // Matches T3 Code's brief single-select confirmation pause before moving to the next question.
    LaunchedEffect(autoAdvanceToken, activeQuestion.id, enabled) {
        if (autoAdvanceToken == 0 || !enabled || !isMultiQuestion || isLastQuestion) return@LaunchedEffect
        delay(170L)
        if (!activeQuestion.multiple && isQuestionSatisfied(activeQuestion) && activeIndex < questions.lastIndex) {
            autoAdvanceToken = 0
            questionIndex = activeIndex + 1
        }
    }

    var isTypingInCustomField by remember(saveKey) { mutableStateOf(false) }
    LaunchedEffect(activeQuestion.id, collapsed) {
        isTypingInCustomField = false
    }

    fun handleOptionClick(question: Question, option: String) {
        if (!enabled) return
        if (!question.multiple && !isMultiQuestion) {
            // Single-question single-select: immediate submit keeps quick-reply ergonomics & tests snappy.
            isTypingInCustomField = false
            selectedOptionsByQuestion = selectedOptionsByQuestion + (question.id to listOf(option))
            customExpandedByQuestion = customExpandedByQuestion + (question.id to false)
            customAnswersByQuestion = customAnswersByQuestion - question.id
            onDraft { it.chosen(question, option) }
            if (onAnswer != null) {
                onAnswer(request.id, mapOf(question.id to listOf(option)), emptyMap())
            } else {
                respond(request.id, "accept", mapOf(question.id to listOf(option)))
            }
            return
        }
        val current = selectedOptionsByQuestion[question.id].orEmpty()
        if (question.multiple) {
            val next = if (option in current) current - option else current + option
            selectedOptionsByQuestion = selectedOptionsByQuestion + (question.id to next)
            onDraft { draftNow -> draftNow.copy(selections = draftNow.selections + (question.id to next)) }
        } else {
            isTypingInCustomField = false
            selectedOptionsByQuestion = selectedOptionsByQuestion + (question.id to listOf(option))
            customExpandedByQuestion = customExpandedByQuestion + (question.id to false)
            customAnswersByQuestion = customAnswersByQuestion - question.id
            onDraft { it.chosen(question, option) }
            if (!isLastQuestion) {
                autoAdvanceToken += 1
            }
        }
    }

    val useTitleInBody = request.title.isNotBlank() &&
        !request.title.equals("Question", ignoreCase = true) &&
        !request.title.equals("user_input", ignoreCase = true) &&
        request.title.trim() != activeQuestion.title.trim() &&
        request.title.length > 28

    val headerLabel = when {
        request.title.isBlank() ||
            request.title.equals("Question", ignoreCase = true) ||
            request.title.equals("user_input", ignoreCase = true) ->
            tr("Question", "问答")
        useTitleInBody -> tr("Needs you", "需要处理")
        questions.size == 1 && request.title.trim() == activeQuestion.title.trim() ->
            tr("Needs you", "需要处理")
        else -> request.title
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ask-question-card")
            .onPreviewKeyEvent { event ->
                if (!enabled || collapsed || isTypingInCustomField) return@onPreviewKeyEvent false
                if (event.type != KeyEventType.KeyDown || event.isMetaPressed || event.isCtrlPressed || event.isAltPressed) {
                    return@onPreviewKeyEvent false
                }
                val optionIdx = digitKeyIndex(event.key)
                if (optionIdx != null && optionIdx in activeQuestion.options.indices) {
                    handleOptionClick(activeQuestion, activeQuestion.options[optionIdx])
                    true
                } else {
                    false
                }
            },
        shape = RoundedCornerShape(16.dp),
        color = c.s1,
        contentColor = c.text,
        border = border,
    ) {
        Column(Modifier.fillMaxWidth()) {
            AskQuestionHeaderRow(
                headerLabel = headerLabel,
                previewText = activeQuestion.title,
                currentStep = activeIndex + 1,
                totalSteps = questions.size,
                collapsed = collapsed,
                onToggleCollapse = { collapsed = !collapsed },
            )

            AnimatedVisibility(
                visible = !collapsed,
                enter = expandVertically(tween(180)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(150)) + fadeOut(tween(120)),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (useTitleInBody) {
                        Text(
                            text = request.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = c.text,
                        )
                    }
                    if (request.detail.isNotBlank()) {
                        Text(
                            text = request.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.muted,
                        )
                    }

                    if (isMultiQuestion) {
                        QuestionStepperBar(
                            questions = questions,
                            activeIndex = activeIndex,
                            isAnswered = { q -> resolvedAnswerFor(q).isNotEmpty() && isQuestionSatisfied(q) },
                            onSelectStep = { target ->
                                autoAdvanceToken = 0
                                questionIndex = target
                            },
                        )
                    }

                    AnimatedContent(
                        targetState = activeQuestion,
                        contentKey = { it.id },
                        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(110)) },
                        label = "ask-question-step",
                    ) { q ->
                        val selected = selectedOptionsByQuestion[q.id].orEmpty()
                        val customText = customAnswersByQuestion[q.id].orEmpty()
                        val customExpanded = customExpandedByQuestion[q.id] == true
                        val customSelected = q.options.isEmpty() || customExpanded ||
                            (customText.isNotBlank() && (q.multiple || selected.isEmpty()))

                        AskQuestionStepBody(
                            question = q,
                            enabled = enabled,
                            selectedOptions = selected,
                            customText = customText,
                            customExpanded = customExpanded,
                            customSelected = customSelected,
                            onOptionClick = { option -> handleOptionClick(q, option) },
                            onToggleCustom = {
                                if (!enabled) return@AskQuestionStepBody
                                val nextOpen = !customExpanded
                                customExpandedByQuestion = customExpandedByQuestion + (q.id to nextOpen)
                                if (!nextOpen) {
                                    isTypingInCustomField = false
                                }
                                if (nextOpen && !q.multiple) {
                                    selectedOptionsByQuestion = selectedOptionsByQuestion - q.id
                                    onDraft { current -> current.copy(selections = current.selections - q.id) }
                                    autoAdvanceToken = 0
                                }
                            },
                            onCustomTextChange = { text ->
                                customAnswersByQuestion = customAnswersByQuestion + (q.id to text)
                                onDraft { current ->
                                    if (q.allowCustomAnswer) current.withCustom(q, text)
                                    else current.copy(custom = current.custom + (q.id to text))
                                }
                                if (text.isNotEmpty() && !q.multiple) {
                                    selectedOptionsByQuestion = selectedOptionsByQuestion - q.id
                                    autoAdvanceToken = 0
                                }
                            },
                            onClearCustom = {
                                isTypingInCustomField = false
                                customAnswersByQuestion = customAnswersByQuestion - q.id
                                onDraft { current -> current.copy(custom = current.custom - q.id) }
                                if (q.options.isNotEmpty()) {
                                    customExpandedByQuestion = customExpandedByQuestion + (q.id to false)
                                }
                            },
                            onCustomFocusChange = { focused -> isTypingInCustomField = focused },
                            onSubmitFromKeyboard = { advanceOrSubmit() },
                        )
                    }

                    val showFooterActions = isMultiQuestion ||
                        activeQuestion.multiple ||
                        activeQuestion.options.isEmpty() ||
                        customExpandedByQuestion[activeQuestion.id] == true ||
                        customAnswersByQuestion[activeQuestion.id].orEmpty().isNotBlank() ||
                        !activeQuestion.required

                    val extras = LocalConversationExtras.current
                    val dismissHandler = extras.onDismissUserInput.takeIf { request.dismissible }
                    if (dismissHandler != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Text(
                                text = tr("Dismiss without answering", "忽略不答"),
                                style = TrefoilType.meta.copy(fontSize = 12.sp, color = c.muted),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = enabled) { dismissHandler(request.id) }
                                    .handPointer(enabled)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showFooterActions,
                        enter = expandVertically(tween(160)) + fadeIn(tween(140)),
                        exit = shrinkVertically(tween(130)) + fadeOut(tween(100)),
                    ) {
                        AskQuestionFooterRow(
                            enabled = enabled,
                            showPrevious = isMultiQuestion && activeIndex > 0,
                            showSkip = !activeQuestion.required &&
                                resolvedAnswerFor(activeQuestion).isEmpty() &&
                                activeQuestion.options.isNotEmpty(),
                            isLastQuestion = isLastQuestion,
                            isMultiQuestion = isMultiQuestion,
                            canPrimary = if (!isLastQuestion) {
                                isQuestionSatisfied(activeQuestion)
                            } else {
                                questions.all(::isQuestionSatisfied)
                            },
                            onPrevious = {
                                autoAdvanceToken = 0
                                if (activeIndex > 0) questionIndex = activeIndex - 1
                            },
                            onSkip = {
                                autoAdvanceToken = 0
                                selectedOptionsByQuestion = selectedOptionsByQuestion - activeQuestion.id
                                customAnswersByQuestion = customAnswersByQuestion - activeQuestion.id
                                customExpandedByQuestion = customExpandedByQuestion + (activeQuestion.id to false)
                                onDraft { current ->
                                    current.copy(
                                        selections = current.selections - activeQuestion.id,
                                        custom = current.custom + (activeQuestion.id to ""),
                                    )
                                }
                                if (!isLastQuestion) {
                                    questionIndex = activeIndex + 1
                                } else {
                                    val firstUnsatisfied = questions.indexOfFirst { q ->
                                        q.id != activeQuestion.id && !isQuestionSatisfied(q)
                                    }
                                    if (firstUnsatisfied >= 0) {
                                        questionIndex = firstUnsatisfied
                                    } else {
                                        submitAll()
                                    }
                                }
                            },
                            onPrimary = { advanceOrSubmit() },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AskQuestionHeaderRow(
    headerLabel: String,
    previewText: String,
    currentStep: Int,
    totalSteps: Int,
    collapsed: Boolean,
    onToggleCollapse: () -> Unit,
) {
    val c = Tf.colors
    val chevronRotation by animateFloatAsState(
        targetValue = if (collapsed) 180f else 0f,
        animationSpec = tween(160),
        label = "chevron-rotation",
    )
    val toggleHint = if (collapsed) {
        tr("Show question and options", "展开问题与选项")
    } else {
        tr("Hide question and options", "收起问题与选项")
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .clickable(onClick = onToggleCollapse)
            .handPointer()
            .padding(start = 14.dp, end = 10.dp, top = 11.dp, bottom = 10.dp)
            .semantics { contentDescription = toggleHint },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusDot(c.amber, size = 7.dp)
        Text(
            text = headerLabel,
            style = TrefoilType.meta.copy(
                color = if (collapsed) c.muted else c.text,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (collapsed) Modifier.widthIn(max = 120.dp) else Modifier.weight(1f),
        )
        if (collapsed) {
            Text(
                text = "·",
                style = TrefoilType.meta,
                color = c.muted.copy(alpha = 0.6f),
            )
            Text(
                text = previewText,
                style = TrefoilType.meta.copy(color = c.text.copy(alpha = 0.85f)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (totalSteps > 1) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = c.s2,
                border = BorderStroke(1.dp, c.line),
            ) {
                RollingNumericText(
                    text = "$currentStep / $totalSteps",
                    style = TrefoilType.mono.copy(fontSize = 11.sp, lineHeight = 14.sp),
                    color = c.muted,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = TfIcons.ChevronDown,
                contentDescription = null,
                tint = c.muted,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = chevronRotation },
            )
        }
    }
}

@Composable
private fun QuestionStepperBar(
    questions: List<Question>,
    activeIndex: Int,
    isAnswered: (Question) -> Boolean,
    onSelectStep: (Int) -> Unit,
) {
    val c = Tf.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        questions.forEachIndexed { idx, q ->
            val active = idx == activeIndex
            val answered = isAnswered(q)
            val barColor by animateColorAsState(
                targetValue = when {
                    active -> c.accent
                    answered -> c.accent.copy(alpha = 0.45f)
                    else -> c.s3
                },
                animationSpec = tween(160),
                label = "step-bar-color",
            )
            Box(
                modifier = Modifier
                    .weight(if (active) 1.35f else 1f)
                    .height(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onSelectStep(idx) }
                    .handPointer()
                    .semantics { role = Role.Tab },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(barColor),
                )
            }
        }
    }
}

@Composable
private fun AskQuestionStepBody(
    question: Question,
    enabled: Boolean,
    selectedOptions: List<String>,
    customText: String,
    customExpanded: Boolean,
    customSelected: Boolean,
    onOptionClick: (String) -> Unit,
    onToggleCustom: () -> Unit,
    onCustomTextChange: (String) -> Unit,
    onClearCustom: () -> Unit,
    onCustomFocusChange: (Boolean) -> Unit,
    onSubmitFromKeyboard: () -> Unit,
) {
    val c = Tf.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        question.header?.takeIf { it.isNotBlank() }?.let { headerText ->
            Text(
                text = headerText,
                style = TrefoilType.section.copy(color = c.muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = question.title,
                style = TrefoilType.message.copy(
                    fontWeight = FontWeight.Medium,
                    color = c.text,
                ),
                modifier = Modifier.weight(1f),
            )
            if (question.multiple) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = c.s2,
                    border = BorderStroke(1.dp, c.line),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Text(
                        text = tr("Multi-select", "可多选"),
                        style = TrefoilType.meta.copy(fontSize = 11.sp, lineHeight = 14.sp),
                        color = c.muted,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }

        if (question.options.isEmpty()) {
            CustomAnswerInputBox(
                value = customText,
                onValueChange = onCustomTextChange,
                onClear = onClearCustom,
                onFocusChange = onCustomFocusChange,
                onSubmit = onSubmitFromKeyboard,
                enabled = enabled && question.allowCustomAnswer,
                autoFocus = false,
                placeholder = tr("Your answer", "您的回答"),
            )
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                question.options.forEachIndexed { index, option ->
                    val isSelected = option in selectedOptions && (!customSelected || question.multiple)
                    val detail = question.optionDetails.getOrNull(index)?.takeIf { it.label == option }
                        ?: question.optionDetails.firstOrNull { it.label == option }
                    AskQuestionOptionRow(
                        label = option,
                        description = detail?.description,
                        preview = detail?.preview,
                        shortcutIndex = if (index < 9) index + 1 else null,
                        multiple = question.multiple,
                        selected = isSelected,
                        enabled = enabled,
                        onClick = { onOptionClick(option) },
                    )
                }

                if (question.acceptsCustom) {
                    AskQuestionCustomOptionRow(
                        multiple = question.multiple,
                        expanded = customExpanded || customText.isNotEmpty(),
                        selected = customSelected,
                        enabled = enabled,
                        customText = customText,
                        onToggle = onToggleCustom,
                        onCustomTextChange = onCustomTextChange,
                        onClearCustom = onClearCustom,
                        onFocusChange = onCustomFocusChange,
                        onSubmit = onSubmitFromKeyboard,
                    )
                }
            }
        }
    }
}

@Composable
private fun AskQuestionOptionRow(
    label: String,
    description: String?,
    preview: String?,
    shortcutIndex: Int?,
    multiple: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val c = Tf.colors
    val rowBg by animateColorAsState(
        targetValue = if (selected) {
            c.accentSoft.copy(alpha = if (c.isDark) 0.72f else 0.85f)
        } else {
            c.s2.copy(alpha = if (c.isDark) 0.50f else 0.65f)
        },
        animationSpec = tween(140),
        label = "option-bg",
    )
    val rowBorderColor by animateColorAsState(
        targetValue = if (selected) c.accent.copy(alpha = 0.78f) else c.line,
        animationSpec = tween(140),
        label = "option-border",
    )
    val stateLabel = if (selected) tr("Selected", "已选择") else tr("Not selected", "未选择")

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        color = rowBg,
        contentColor = if (selected) c.text else c.text.copy(alpha = 0.88f),
        border = BorderStroke(if (selected) 1.25.dp else 1.dp, rowBorderColor),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .focusRing(RoundedCornerShape(12.dp))
            .handPointer(enabled)
            .semantics {
                this.selected = selected
                this.role = if (multiple) Role.Checkbox else Role.RadioButton
                this.stateDescription = stateLabel
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SelectionIndicator(multiple = multiple, checked = selected)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = label,
                    style = TrefoilType.preview.copy(
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        color = if (selected) c.text else c.text.copy(alpha = 0.9f),
                    ),
                )
                if (!description.isNullOrBlank()) {
                    Text(
                        text = description,
                        style = TrefoilType.meta.copy(fontSize = 12.sp),
                        color = c.muted,
                    )
                }
                if (!preview.isNullOrBlank()) {
                    Text(
                        text = preview,
                        style = TrefoilType.mono,
                        color = c.muted,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp)
                            .background(c.s1.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
            if (shortcutIndex != null) {
                OptionShortcutBadge(index = shortcutIndex, selected = selected)
            }
        }
    }
}

@Composable
private fun AskQuestionCustomOptionRow(
    multiple: Boolean,
    expanded: Boolean,
    selected: Boolean,
    enabled: Boolean,
    customText: String,
    onToggle: () -> Unit,
    onCustomTextChange: (String) -> Unit,
    onClearCustom: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSubmit: () -> Unit,
) {
    val c = Tf.colors
    val rowBg by animateColorAsState(
        targetValue = if (selected) {
            c.accentSoft.copy(alpha = if (c.isDark) 0.72f else 0.85f)
        } else {
            c.s2.copy(alpha = if (c.isDark) 0.50f else 0.65f)
        },
        animationSpec = tween(140),
        label = "custom-bg",
    )
    val rowBorderColor by animateColorAsState(
        targetValue = if (selected) c.accent.copy(alpha = 0.78f) else c.line,
        animationSpec = tween(140),
        label = "custom-border",
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = rowBg,
        contentColor = c.text,
        border = BorderStroke(if (selected) 1.25.dp else 1.dp, rowBorderColor),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(enabled = enabled, onClick = onToggle)
                    .handPointer(enabled)
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .semantics {
                        this.selected = selected
                        this.role = if (multiple) Role.Checkbox else Role.RadioButton
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SelectionIndicator(multiple = multiple, checked = selected)
                Text(
                    text = tr("Other…", "其他（自定义输入）"),
                    style = TrefoilType.preview.copy(
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        color = if (selected) c.text else c.muted,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (selected) c.accent.copy(alpha = 0.2f) else c.s3.copy(alpha = 0.75f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = TfIcons.PenLine,
                        contentDescription = null,
                        tint = if (selected) c.accent else c.muted,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(tween(180)) + fadeIn(tween(150)),
                exit = shrinkVertically(tween(150)) + fadeOut(tween(110)),
            ) {
                Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                    CustomAnswerInputBox(
                        value = customText,
                        onValueChange = onCustomTextChange,
                        onClear = onClearCustom,
                        onFocusChange = onFocusChange,
                        onSubmit = onSubmit,
                        enabled = enabled,
                        autoFocus = true,
                        placeholder = tr("Type your answer…", "输入您的自定义回答…"),
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomAnswerInputBox(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onSubmit: () -> Unit,
    enabled: Boolean,
    autoFocus: Boolean,
    placeholder: String,
) {
    val c = Tf.colors
    val focusRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }

    val latestOnFocusChange by rememberUpdatedState(onFocusChange)
    LaunchedEffect(autoFocus) {
        if (autoFocus && enabled) {
            runCatching { focusRequester.requestFocus() }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (focused) {
                focused = false
            }
            latestOnFocusChange(false)
        }
    }

    val fieldBorderColor by animateColorAsState(
        targetValue = if (focused) c.accent.copy(alpha = 0.85f) else c.line,
        animationSpec = tween(140),
        label = "input-border",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.bg.copy(alpha = if (c.isDark) 0.65f else 0.92f))
            .border(1.dp, fieldBorderColor, RoundedCornerShape(10.dp))
            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = TrefoilType.preview,
                    color = c.muted.copy(alpha = 0.75f),
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                textStyle = TrefoilType.preview.copy(color = c.text),
                cursorBrush = SolidColor(c.accent),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { state ->
                        focused = state.isFocused
                        latestOnFocusChange(state.isFocused)
                    }
                    .testTag("ask-question-custom-input"),
            )
        }
        if (value.isNotEmpty() && enabled) {
            val clearDesc = tr("Clear", "清空")
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(c.s2)
                    .clickable(onClick = onClear)
                    .handPointer()
                    .semantics {
                        role = Role.Button
                        contentDescription = clearDesc
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = TfIcons.Close,
                    contentDescription = null,
                    tint = c.muted,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun SelectionIndicator(multiple: Boolean, checked: Boolean) {
    val c = Tf.colors
    val bgColor by animateColorAsState(
        targetValue = if (checked) c.accent else c.bg.copy(alpha = 0.45f),
        animationSpec = tween(140),
        label = "indicator-bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) c.accent else c.muted.copy(alpha = 0.55f),
        animationSpec = tween(140),
        label = "indicator-border",
    )
    val shape = if (multiple) RoundedCornerShape(5.dp) else CircleShape

    Box(
        modifier = Modifier
            .size(18.dp)
            .clip(shape)
            .background(bgColor)
            .border(1.5.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) {
            if (multiple) {
                Icon(
                    imageVector = TfIcons.Check,
                    contentDescription = null,
                    tint = c.onAccent,
                    modifier = Modifier.size(12.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(c.onAccent),
                )
            }
        }
    }
}

@Composable
private fun OptionShortcutBadge(index: Int, selected: Boolean) {
    val c = Tf.colors
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) c.accent.copy(alpha = 0.20f) else c.s3.copy(alpha = 0.85f))
            .border(
                width = 1.dp,
                color = if (selected) c.accent.copy(alpha = 0.45f) else c.line,
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = index.toString(),
            style = TrefoilType.mono.copy(
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = if (selected) c.accent else c.muted,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AskQuestionFooterRow(
    enabled: Boolean,
    showPrevious: Boolean,
    showSkip: Boolean,
    isLastQuestion: Boolean,
    isMultiQuestion: Boolean,
    canPrimary: Boolean,
    onPrevious: () -> Unit,
    onSkip: () -> Unit,
    onPrimary: () -> Unit,
) {
    val c = Tf.colors
    val primaryLabel = when {
        !isLastQuestion -> tr("Next question", "下一题")
        isMultiQuestion -> tr("Submit answers", "提交回答")
        else -> tr("Submit answer", "提交回答")
    }

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showPrevious) {
            Surface(
                onClick = onPrevious,
                enabled = enabled,
                shape = RoundedCornerShape(20.dp),
                color = c.s2,
                contentColor = c.text,
                border = BorderStroke(1.dp, c.line),
                modifier = Modifier
                    .alpha(if (enabled) 1f else 0.4f)
                    .focusRing(RoundedCornerShape(20.dp))
                    .handPointer(enabled)
                    .semantics { role = Role.Button },
            ) {
                Row(
                    modifier = Modifier
                        .height(40.dp)
                        .padding(start = 12.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = TfIcons.ChevronRight,
                        contentDescription = null,
                        modifier = Modifier
                            .size(15.dp)
                            .graphicsLayer { rotationZ = 180f },
                    )
                    Text(
                        text = tr("Previous", "上一题"),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }

        if (showSkip) {
            TfButton(
                label = tr("Skip", "跳过"),
                onClick = onSkip,
                enabled = enabled,
                primary = false,
            )
        }

        TfButton(
            label = primaryLabel,
            onClick = onPrimary,
            enabled = enabled && canPrimary,
            primary = true,
        )
    }
}

private fun digitKeyIndex(key: Key): Int? = when (key) {
    Key.One, Key.NumPad1 -> 0
    Key.Two, Key.NumPad2 -> 1
    Key.Three, Key.NumPad3 -> 2
    Key.Four, Key.NumPad4 -> 3
    Key.Five, Key.NumPad5 -> 4
    Key.Six, Key.NumPad6 -> 5
    Key.Seven, Key.NumPad7 -> 6
    Key.Eight, Key.NumPad8 -> 7
    Key.Nine, Key.NumPad9 -> 8
    else -> null
}
