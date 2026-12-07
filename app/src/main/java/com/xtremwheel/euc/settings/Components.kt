package com.xtremwheel.euc.settings

import android.app.Activity
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.util.Patterns
import androidx.annotation.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import com.xtremwheel.euc.XtremwheelApp
import com.xtremwheel.euc.ui.theme.LocalXwPalette
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import com.xtremwheel.euc.utils.ThemeEnum
import com.xtremwheel.euc.utils.ThemeIconEnum
import com.xtremwheel.euc.utils.ThemeManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@Composable
fun clickablePref(
    name: String,
    modifier: Modifier = Modifier,
    themeIcon: ThemeIconEnum? = null,
    desc: String = "",
    showArrowIcon: Boolean = true,
    showDiv: Boolean = true,
    onClick: () -> Unit,
) {
    prefSurface(
        modifier = modifier,
        onClick = onClick,
    ) {
        baseSettings(
            name = name,
            themeIcon = themeIcon,
            desc = desc,
            showDiv = showDiv,
            rightContent = {
                if (showArrowIcon) {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        tint = LocalXwPalette.current.accent.copy(alpha = 0.85f),
                        contentDescription = "Suivant"
                    )
                }
            }
        )
    }
}

/** Réglage texte : la valeur actuelle s'affiche dessous, un appui ouvre la saisie. */
@Composable
fun textPref(
    name: String,
    themeIcon: ThemeIconEnum? = null,
    hint: String = "",
    default: String = "",
    showDiv: Boolean = true,
    onChanged: (newValue: String) -> Unit,
) {
    var value by remember { mutableStateOf(default) }
    var showDialog by remember { mutableStateOf(false) }
    if (showDialog) {
        var edited by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
        val focusRequester = remember { FocusRequester() }
        val onDone = {
            value = edited.text.trim()
            onChanged(value)
            showDialog = false
        }
        AlertDialog(
            shape = RoundedCornerShape(26.dp),
            onDismissRequest = { showDialog = false },
            title = { Text(name) },
            text = {
                Column {
                    OutlinedTextField(
                        value = edited,
                        onValueChange = { edited = it },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onDone() }),
                        shape = RoundedCornerShape(14.dp),
                    )
                    if (hint.isNotEmpty()) {
                        Text(
                            text = hint,
                            modifier = Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalXwPalette.current.textDim,
                        )
                    }
                }
                LaunchedEffect(Unit) { focusRequester.requestFocus() }
            },
            dismissButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
            confirmButton = {
                Button(onClick = onDone) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
    clickablePref(
        name = name,
        themeIcon = themeIcon,
        desc = value,
        showArrowIcon = true,
        showDiv = showDiv,
    ) {
        showDialog = true
    }
}

@Composable
fun switchPref(
    name: String,
    themeIcon: ThemeIconEnum? = null,
    desc: String = "",
    default: Boolean = false,
    defaultState: MutableState<Boolean>? = null,
    showDiv: Boolean = true,
    onClick: (checked: Boolean) -> Unit
) {
    val mutableState = defaultState ?: remember { mutableStateOf(default) }
    baseSettings(
        name = name,
        desc = desc,
        themeIcon = themeIcon,
        showDiv = showDiv,
        rightContent = {
            Switch(
                colors = LocalXwPalette.current.switchColors(),
                checked = mutableState.value,
                onCheckedChange = {
                    mutableState.value = it
                    onClick(it)
                },
            )
        }
    )
}

@Composable
fun sliderPref(
    name: String,
    themeIcon: ThemeIconEnum? = null,
    desc: String = "",
    position: Float = 0f,
    min: Float = 0f,
    max: Float = 100f,
    @StringRes unit: Int = 0,
    visualMultiple: Float = 1f,
    format: String = "%.0f",
    showSwitch: Boolean = false,
    valueWhenSwitchOff: Float = min,
    disableSwitchAtMin: Boolean = false,
    showDiv: Boolean = true,
    onChanged: (newPosition: Float) -> Unit
) {
    // if the dialog is visible
    var isDialogShown by remember { mutableStateOf(false) }
    var sliderPosition by remember { mutableFloatStateOf(position * visualMultiple) }
    var prevPosition by remember { mutableFloatStateOf(position * visualMultiple) }
    val minV = min * visualMultiple
    val maxV = max * visualMultiple

    LaunchedEffect(position) {
        sliderPosition = position * visualMultiple
    }

    val showSlider = !(disableSwitchAtMin && sliderPosition == minV)
    val unitStr = if (unit != 0) {
        " " + stringResource(unit)
    } else {
        ""
    }

    if (isDialogShown) {
        val tv = String.format(Locale.US, format, sliderPosition)
        var textValue by remember { mutableStateOf(TextFieldValue(tv, TextRange(0, tv.length))) }
        val onDone = {
            isDialogShown = false
            sliderPosition = textValue.text.toFloat()
            onChanged(sliderPosition / visualMultiple)
        }
        var isError by remember { mutableStateOf(sliderPosition !in minV..maxV) }
        AlertDialog(
            onDismissRequest = {
                isDialogShown = false
            },
            title = {
                Text(name)
            },
            text = {
                var errorText by remember { mutableStateOf("") }
                val invalidNumberText = stringResource(R.string.invalid_number)
                val focusRequester = remember { FocusRequester() }
                TextField(
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    value = textValue,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (!isError) {
                                onDone()
                            }
                        }
                    ),
                    onValueChange = {
                        val f = it.text.toFloatOrNull()
                        if (f != null && f in minV..maxV) {
                            isError = false
                            errorText = ""
                        } else {
                            isError = true
                            errorText = when {
                                f == null -> invalidNumberText
                                f > maxV -> "Max = ${String.format(format, maxV)}"
                                f < minV -> "Min = ${String.format(format, minV)}"
                                else -> ""
                            }
                        }
                        textValue = it
                    },
                    singleLine = true,
                    suffix = {
                        Text(
                            text = unitStr,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    isError = isError,
                    supportingText = {
                        Text(
                            text = errorText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    textStyle = TextStyle.Default.copy(fontSize = 32.sp),
                )

                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            },
            dismissButton = {
                TextButton(
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.secondary
                    ),
                    onClick = {
                    isDialogShown = false
                }) {
                    Text(stringResource(id = android.R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    enabled = !isError,
                    onClick = onDone
                ) {
                    Text(stringResource(id = android.R.string.ok))
                }
            },
            properties = DialogProperties(
                dismissOnClickOutside = false,
                dismissOnBackPress = false,
            )
        )
    }

    baseSettings(
        name = name,
        desc = desc,
        themeIcon = themeIcon,
        showDiv = showDiv,
        rightContent = {
            if (showSwitch) {
                val offValue = valueWhenSwitchOff * visualMultiple
                Switch(
                    colors = LocalXwPalette.current.switchColors(),
                    checked = disableSwitchAtMin && sliderPosition != offValue,
                    onCheckedChange = {
                        if (!it) {
                            prevPosition = sliderPosition
                            sliderPosition = offValue
                        } else {
                            if (prevPosition == offValue) {
                                prevPosition = offValue + 1f
                            }
                            sliderPosition = prevPosition
                        }
                        onChanged(sliderPosition / visualMultiple)
                    },
                )
            }
            /* else {
                IconButton(
                    onClick = { isDialogShown = true }
                ) {
                    Icon(
                        Icons.Rounded.Info,
                        tint = MaterialTheme.colorScheme.primary,
                        contentDescription = "Informations"
                    )
                }
            } */
        },
        bottomContent = {
            AnimatedVisibility(showSlider) {
                Row {
                    Slider(
                        value = sliderPosition,
                        onValueChange = { sliderPosition = it },
                        valueRange = min * visualMultiple..max * visualMultiple,
                        onValueChangeFinished = {
                            onChanged(sliderPosition / visualMultiple)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = LocalXwPalette.current.accent,
                            activeTrackColor = LocalXwPalette.current.accent,
                            inactiveTrackColor = Color(0x26FFFFFF),
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    val maxCardWidth =
                        if ((String.format(format, max * visualMultiple)).length < 4) {
                            60.dp
                        } else {
                            100.dp
                        }
                    Card(
                        modifier = Modifier
                            .sizeIn(maxWidth = maxCardWidth)
                            .padding(
                                top = 8.dp,
                                start = 8.dp
                            ).clickable {
                                isDialogShown = true
                            },
                        shape = RoundedCornerShape(10.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = LocalXwPalette.current.iconChip,
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp, LocalXwPalette.current.accent.copy(alpha = 0.35f)),
                    ) {
                        Text(
                            text = String.format(format, sliderPosition),
                            maxLines = 1,
                            modifier = Modifier.padding(6.dp).fillMaxWidth(),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.primary
                            ),
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (unitStr.isNotEmpty()) {
                        Text(
                            text = unitStr,
                            maxLines = 1,
                            modifier = Modifier.padding(
                                top = 14.dp,
                                start = 2.dp
                            ),
                            style = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.primary
                            ),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    )
}

/** Carte arrondie, translucide, au liseré dégradé aux couleurs du thème. */
@Composable
fun xwCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val xw = LocalXwPalette.current
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(xw.card)
            .border(1.dp, xw.edge, shape)
            .border(1.dp, Color(0x0DFFFFFF), shape),
    ) {
        CompositionLocalProvider(LocalInXwCard provides true) { content() }
    }
}

/** Vrai à l'intérieur d'une carte : les réglages isolés deviennent sinon des tuiles. */
val LocalInXwCard = compositionLocalOf { false }

private val TileShape = RoundedCornerShape(16.dp)

/** Tuile arrondie pour un réglage hors groupe (aucun effet dans une carte). */
@Composable
fun Modifier.xwTile(): Modifier {
    if (LocalInXwCard.current) return this
    val xw = LocalXwPalette.current
    return this
        .padding(vertical = 5.dp)
        .clip(TileShape)
        .background(xw.card)
        .border(1.dp, Brush.horizontalGradient(listOf(xw.accent.copy(alpha = 0.30f), Color(0x14FFFFFF))), TileShape)
}

/** Ligne cliquable : tuile si isolée, ligne de carte sinon. */
@Composable
private fun prefSurface(
    modifier: Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val inCard = LocalInXwCard.current
    Surface(
        color = Color.Transparent,
        shape = if (inCard) RectangleShape else TileShape,
        modifier = modifier.fillMaxWidth().xwTile(),
        onClick = onClick,
    ) {
        CompositionLocalProvider(LocalInXwCard provides true, content = content)
    }
}

@Composable
fun group(
    name: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val xw = LocalXwPalette.current
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        var contentVisible by remember { mutableStateOf(true) }
        val rotation by animateFloatAsState(if (contentVisible) 0f else -90f, label = "chevron")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { contentVisible = !contentVisible }
                .padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(16.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Brush.verticalGradient(listOf(xw.accent, xw.accent2)))
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                modifier = Modifier.weight(1f),
                text = name.uppercase(),
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp,
                ),
                color = xw.cardHeader,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = xw.textDim,
                modifier = Modifier.size(20.dp).rotate(rotation),
            )
        }
        AnimatedVisibility(contentVisible) {
            xwCard {
                content()
            }
        }
    }
}

@Composable
fun list(
    name: String,
    modifier: Modifier = Modifier,
    desc: String = "",
    themeIcon: ThemeIconEnum? = null,
    entries: Map<String, String> = mapOf(),
    defaultKey: String = "",
    showDiv: Boolean = true,
    onSelect: (selected: Pair<String, String>) -> Unit = {},
) {
    val keys = entries.keys.toTypedArray()

    var selectedIndex by remember { mutableStateOf(defaultKey) }
    var showDialog by remember { mutableStateOf(false) }

    if (showDialog && keys.isNotEmpty()) {
        AlertDialog(
            shape = RoundedCornerShape(26.dp),
            onDismissRequest = { showDialog = false },
            title = {
                Row(modifier = Modifier.padding(start = 8.dp)) {
                    if (themeIcon != null) {
                        Icon(
                            painter = painterResource(id = ThemeManager.getId(themeIcon)),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp).padding(end = 8.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            },
            text = {
                LazyColumn {
                    items(items = keys) { key ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selectedIndex == key,
                                    onClick = {
                                        selectedIndex = key
                                        onSelect(Pair(key, entries[key] ?: ""))
                                        showDialog = false
                                    },
                                    role = Role.RadioButton
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedIndex == key,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(),
                                modifier = Modifier.padding(8.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = entries[key] ?: "",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showDialog = false }) {
                    Text(stringResource(id = android.R.string.ok))
                }
            },
            properties = DialogProperties(
                dismissOnClickOutside = false,
            )
        )
    }

    val onClick: () -> Unit = {
        showDialog = true
    }
    prefSurface(
        modifier = modifier,
        onClick = onClick,
    ) {
        baseSettings(
            name = name,
            desc = desc,
            themeIcon = themeIcon,
            showDiv = showDiv,
            rightContent = {
                if (selectedIndex != "") {
                    Text(
                        maxLines = 2,
                        text = entries[selectedIndex] ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalXwPalette.current.accent,
                        textAlign = TextAlign.End,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun multiList(
    name: String,
    modifier: Modifier = Modifier,
    desc: String = "",
    themeIcon: ThemeIconEnum? = null,
    entries: Map<String, String> = mapOf(),
    keyIcons: Map<String, Int> = mapOf(),
    defaultKeys: List<String> = listOf(),
    useSort: Boolean = false,
    showDiv: Boolean = true,
    onChecked: (selectedKeys: List<String>) -> Unit,
) {
    val keys = entries.keys.toList()
    var selectedIndex by remember { mutableStateOf(defaultKeys.distinct()) }
    // if selected keys are not in the list, then find them in the values
    if (!keys.containsAll(selectedIndex)) {
        selectedIndex = entries.filter { selectedIndex.contains(it.value) }.keys.toList()
    }
    var showDialog by remember { mutableStateOf(false) }

    if (showDialog) {
        AlertDialog(
            shape = RoundedCornerShape(26.dp),
            onDismissRequest = { showDialog = false },
            title = {
                Row(modifier = Modifier.padding(start = 8.dp)) {
                    if (themeIcon != null) {
                        Icon(
                            painter = painterResource(id = ThemeManager.getId(themeIcon)),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp).padding(end = 8.dp),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            },
            text = {
                val getItems = {
                    if (useSort) {
                        selectedIndex + keys.filter { i -> !selectedIndex.contains(i) }
                    } else {
                        keys
                    }
                }
                var items by remember {
                    mutableStateOf(getItems())
                }
                LazyColumn {
                    items(items = items, key = { it }) { key ->
                        val checked = selectedIndex.contains(key)
                        val onCheckedChange: (Boolean) -> Unit = {
                            selectedIndex = if (it) {
                                selectedIndex + key
                            } else {
                                selectedIndex - key
                            }
                            if (useSort) {
                                items = getItems()
                            }
                            onChecked(selectedIndex)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 4.dp)
                                .selectable(
                                    selected = checked,
                                    onClick = {
                                        onCheckedChange(!checked)
                                    },
                                    role = Role.Checkbox
                                )
                                .animateItem(
                                    placementSpec = tween(300)
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = onCheckedChange,
                                colors = CheckboxDefaults.colors(),
                                modifier = Modifier.size(32.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            if (keyIcons.containsKey(key)) {
                                Icon(
                                    painter = painterResource(id = keyIcons[key]!!),
                                    contentDescription = null,
                                    modifier = Modifier.size(32.dp),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                text = entries[key] ?: "",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showDialog = false }) {
                    Text(stringResource(id = android.R.string.ok))
                }
            },
            properties = DialogProperties(
                dismissOnClickOutside = false,
            )
        )
    }

    prefSurface(
        modifier = modifier,
        onClick = { showDialog = true },
    ) {
        baseSettings(
            name = name,
            desc = desc,
            themeIcon = themeIcon,
            showDiv = showDiv,
            rightContent = {
                if (selectedIndex.isNotEmpty()) {
                    Text(
                        maxLines = 1,
                        text = selectedIndex.size.toString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalXwPalette.current.accent,
                        textAlign = TextAlign.End,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        )
    }
}

@Composable
fun alarmsList(
    name: String,
    desc: String = "",
    themeIcon: ThemeIconEnum? = null,
    default: Uri = Uri.EMPTY,
    showDiv: Boolean = true,
    onSelect: (selected: Pair<String, Uri>) -> Unit = {},
) {
    val context = LocalContext.current
    val manager by lazy {
        RingtoneManager(context as Activity).apply {
            setType(RingtoneManager.TYPE_ALARM)
        }
    }

    val nameTitle = if (default != Uri.EMPTY) {
        manager.getRingtonePosition(default).let { position ->
            manager.getRingtone(position)?.getTitle(context)
        } ?: name
    } else {
        name
    }

    var perfName by remember { mutableStateOf(nameTitle) }
    var showDialog by remember { mutableStateOf(false) }

    clickablePref(
        name = perfName,
        desc = desc,
        themeIcon = themeIcon,
        showDiv = showDiv,
    ) {
        showDialog = true
    }

    if (showDialog) {
        val cursor = manager.cursor
        val ringtones = mutableListOf<Pair<String, Uri>>()
        while (cursor.moveToNext()) {
            val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX)
            val ringtoneURI = manager.getRingtoneUri(cursor.position)
            ringtones.add(title to ringtoneURI)
        }

        var currentRingtone: Ringtone? by remember { mutableStateOf(null) }
        var selectedIndex by remember { mutableStateOf(default) }
        val listState = rememberLazyListState()

        AlertDialog(
            onDismissRequest = { },
            title = {
                Row(modifier = Modifier.padding(start = 8.dp)) {
                    Text(
                        text = stringResource(R.string.use_custom_beep_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            },
            text = {
                LazyColumn(state = listState) {
                    items(items = ringtones) { key ->
                        Row (
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .fillMaxWidth()
                                .selectable(
                                    selected = selectedIndex == key.second,
                                    onClick = {
                                        val needPlay = selectedIndex != key.second ||
                                                currentRingtone == null ||
                                                currentRingtone?.isPlaying == false
                                        selectedIndex = key.second
                                        currentRingtone?.stop()
                                        if (needPlay) {
                                            currentRingtone = manager.getRingtone(manager.getRingtonePosition(key.second))
                                            currentRingtone?.play()
                                        }
                                        perfName = key.first
                                        onSelect(key)
                                    },
                                    role = Role.RadioButton
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedIndex == key.second,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(),
                                modifier = Modifier.padding(8.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = key.first,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                LaunchedEffect(key1 = Unit) {
                    val defaultIndex = ringtones.indexOfFirst { it.second == default }
                    if (defaultIndex != -1) {
                        listState.animateScrollToItem(defaultIndex)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showDialog = false
                    currentRingtone?.stop()
                }) {
                    Text(stringResource(id = android.R.string.ok))
                }
            },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
            )
        )
    }
}

@Composable
fun clickableAndAlert(
    name: String,
    desc: String = "",
    alertDesc: String = "",
    themeIcon: ThemeIconEnum? = null,
    showDiv: Boolean = true,
    condition: () -> Boolean = { true },
    confirmButtonText: String = name,
    onConfirm: () -> Unit,
) {
    var showDialog by remember { mutableStateOf(false) }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(name) },
            text = {
                Text(alertDesc)
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConfirm()
                        showDialog = false
                    },
                ) {
                    Text(confirmButtonText)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDialog = false },
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
    clickablePref(
        name = name,
        desc = desc,
        themeIcon = themeIcon,
        showDiv = showDiv,
    ) {
        if (condition()) {
            showDialog = true
        }
    }
}

@Composable
fun baseSettings(
    name: String,
    desc: String = "",
    themeIcon: ThemeIconEnum? = null,
    showDiv: Boolean = true,
    rightContent: @Composable BoxScope.() -> Unit = { },
    bottomContent: @Composable (BoxScope.() -> Unit)? = null,
) {
    val xw = LocalXwPalette.current
    val isolated = !LocalInXwCard.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .xwTile()
            .padding(
                start = 16.dp,
                end = 12.dp,
                top = 14.dp,
                bottom = 0.dp)
    ) {
        Row (
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            Column(
                modifier = Modifier.weight(1f)
                    .padding(end = 16.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Row (
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Start,
                ) {
                    if (themeIcon != null) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(xw.iconChip)
                                .border(1.dp, xw.accent.copy(alpha = 0.22f), RoundedCornerShape(11.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(id = ThemeManager.getId(themeIcon)),
                                contentDescription = "",
                                tint = xw.accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                    }
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            color = xw.text,
                            fontWeight = FontWeight.Medium,
                        ),
                        textAlign = TextAlign.Start,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (desc.isNotEmpty()) {
                    Text(
                        modifier = Modifier.padding(
                            top = 4.dp,
                            start = if (themeIcon != null) 50.dp else 0.dp
                        ),
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = xw.textDim,
                        textAlign = TextAlign.Start,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            // Valeur à droite plafonnée : sinon un libellé long écrase le titre (lettre par lettre).
            Box(modifier = Modifier.widthIn(max = 150.dp))
            {
                rightContent()
            }
        }
        if (bottomContent != null) {
            Box(modifier = Modifier.fillMaxWidth().padding(top = 8.dp) )
            {
                bottomContent()
            }
        }
        if (showDiv && !isolated) {
            HorizontalDivider(
                modifier = Modifier.padding(
                    top = 14.dp,
                    start = if (themeIcon != null) 50.dp else 0.dp
                ),
                thickness = 1.dp,
                color = xw.divider,
            )
        } else {
            Spacer(modifier = Modifier.padding(top = 14.dp))
        }
    }
}

@Composable
fun loginAlertDialog(
    title: String,
    loginPlaceholder: String = stringResource(R.string.email),
    passwordPlaceholder: String = stringResource(R.string.password),
    onDismiss: () -> Unit,
    /* return: success, error message */
    onConfirm: suspend (login: String, password: String) -> Pair<Boolean, String>,
){
    var login by rememberSaveable { mutableStateOf("") }
    var isLoginError by rememberSaveable { mutableStateOf(false) }
    var errorMessage by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    val body = @Composable {
        Column {
            TextField(
                value = login,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                onValueChange = {
                    isLoginError = !Patterns.EMAIL_ADDRESS.matcher(it).matches()
                    login = it
                },
                placeholder = { Text(loginPlaceholder) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Login,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = Color.Gray,
                    )
                },
                isError = isLoginError,
                supportingText = {
                    if (isLoginError && errorMessage.isNotEmpty()) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                trailingIcon = {
                    if (isLoginError) {
                        Icon(Icons.Filled.Error, "error", tint = MaterialTheme.colorScheme.error)
                    }
                },
            )
            Spacer(modifier = Modifier.height(32.dp))
            TextField(
                value = password,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                onValueChange = { password = it },
                placeholder = { Text(passwordPlaceholder) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Password,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = Color.Gray,
                    )
                },
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    val image = if (passwordVisible)
                        Icons.Filled.Visibility
                    else Icons.Filled.VisibilityOff
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(imageVector = image, contentDescription = null)
                    }
                },
            )
        }
    }
    var showDialog by rememberSaveable { mutableStateOf(true) }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = body,
            confirmButton = {
                Button(
                    onClick = {
                        isLoginError = false
                        errorMessage = ""
                        val scope = CoroutineScope(Dispatchers.IO + Job())
                        scope.launch {
                            val result = onConfirm(login, password)
                            if (result.first) {
                                showDialog = false
                            } else {
                                isLoginError = true
                                errorMessage = result.second
                            }
                        }
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismiss,
                ) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Preview
@Composable
private fun baseSettingsPreview(appConfig: AppConfig = koinInject()) {
    baseSettings(
        name = stringResource(R.string.auto_log_title),
        desc = stringResource(R.string.auto_log_description),
        themeIcon = ThemeIconEnum.SettingsAutoLog,
        rightContent = {
            Switch(
                checked = true,
                onCheckedChange = {},
            )
        },
        bottomContent = {
            Text("bottom")
        }
    )
}

@Preview
@Composable
private fun clickablePreview(appConfig: AppConfig = koinInject()) {
    clickablePref(
        name = stringResource(R.string.speed_settings_title),
        themeIcon = ThemeIconEnum.SettingsSpeedometer
    ) { }
}

@Preview
@Composable
private fun clickablePreview2(appConfig: AppConfig = koinInject()) {
    clickablePref(
        name = stringResource(R.string.donate_title),
        themeIcon = ThemeIconEnum.SettingsDonate,
        showArrowIcon = false
    ) { }
}

@Preview
@Composable
private fun clickablePreview3(appConfig: AppConfig = koinInject()) {
    clickablePref(
        name = stringResource(R.string.beep_on_volume_up_title),
        desc = stringResource(R.string.beep_on_volume_up_description),
        themeIcon = ThemeIconEnum.SettingsDonate,
        showArrowIcon = true
    ) { }
}

@Preview
@Composable
private fun clickablePreview4(appConfig: AppConfig = koinInject()) {
    clickablePref(
        name = stringResource(R.string.beep_on_volume_up_title),
        showArrowIcon = false
    ) { }
}

@Preview
@Composable
private fun switchPreview(appConfig: AppConfig = koinInject()) {
    switchPref(
        name = stringResource(R.string.use_eng_title),
        desc = stringResource(R.string.use_eng_description),
        themeIcon = ThemeIconEnum.SettingsLanguage,
        default = true
    ) { }
}

@Preview
@Composable
private fun switchPreview2(appConfig: AppConfig = koinInject()) {
    switchPref(
        name = stringResource(R.string.use_eng_title),
        themeIcon = ThemeIconEnum.SettingsLanguage,
        default = false
    ) { }
}

@Preview
@Composable
private fun sliderPreview(appConfig: AppConfig = koinInject()) {
    sliderPref(
        name = stringResource(R.string.alarm_1_battery_title),
        themeIcon = ThemeIconEnum.MenuMiBandAlarm,
        desc = stringResource(R.string.alarm_1_battery_description),
    ) { }
}

@Preview
@Composable
private fun sliderPreview2(appConfig: AppConfig = koinInject()) {
    sliderPref(
        name = stringResource(R.string.alarm_factor2_title),
        desc = stringResource(R.string.alarm_factor2_description),
        position = 50f,
        min = 10f,
        max = 60f,
        format = "%.2f"
    ) { }
}

@Preview
@Composable
private fun sliderPreview3(appConfig: AppConfig = koinInject()) {
    sliderPref(
        name = stringResource(R.string.alarm_factor2_title),
        position = 66.66f,
        min = 60f,
        max = 70f,
        visualMultiple = 2f,
        format = "%.2f"
    ) { }
}

@Preview
@Composable
private fun sliderPreview4(appConfig: AppConfig = koinInject()) {
    sliderPref(
        name = stringResource(R.string.warning_speed_period_title),
        desc = stringResource(R.string.warning_speed_period_description),
        position = 10f,
        min = 0f,
        max = 50f,
        showSwitch = true,
        disableSwitchAtMin = true,
        unit = R.string.sec,
        format = "%.0f"
    ) { }
}

@Preview
@Composable
private fun listPreview(appConfig: AppConfig = koinInject()) {
    list(
        name = stringResource(R.string.app_theme_title),
        desc = stringResource(R.string.app_theme_description),
        entries = ThemeEnum.entries.associate { it.value.toString() to stringResource(it.label) },
        defaultKey = ThemeEnum.Original.value.toString(),
    )
}

@Preview
@Composable
private fun multiListPreview(appConfig: AppConfig = koinInject()) {
    multiList(
        name = stringResource(R.string.view_blocks_title),
        desc = stringResource(R.string.view_blocks_description),
        themeIcon = ThemeIconEnum.SettingsBlocks,
        entries = mapOf(
            "1" to "Just one",
            "2" to "Just two",
            "3" to "Just three",
            "4" to "Just four",
            "5" to "Just five",
            "6" to "Just six",
            "7" to "Just seven",
            "8" to "Just eight",
            "9" to "Just nine",
            "10" to "Just ten",
            "11" to "Just eleven",
            "12" to "Just twelve",
            "13" to "Just thirteen",
            "14" to "Just fourteen",
        ),
        defaultKeys = listOf("12", "2"),
    ) { }
}

@Preview
@Composable
fun loginAlertDialogPreview(appConfig: AppConfig = koinInject()) {
    loginAlertDialog(
        title = "Login Preview 3",
        onDismiss = { }
    ) { login, password ->
        suspendCoroutine {
            it.resume(Pair(login == "test" || password == "test", "Type 'test' as login"))
        }
    }
}