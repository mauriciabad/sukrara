// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.field

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExpandedFullScreenContainedSearchBar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarState
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.rememberContainedSearchBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.message.MessageHost
import kotlinx.coroutines.launch

/**
 * The search of one page's list (#315: the infusion sets, the sensors): Material 3's contained search bar, the same as on
 * Settings' first page. On the page it is the round bar that says what it looks in ([placeholder]); a tap takes it to the
 * top with the keyboard, and the list goes on under it, [list] for what is typed ("" = the whole list, so nothing
 * disappears at the tap). The arrow or Back puts it back, emptied; × empties it. The library's bar only types while it
 * is open (closed, it holds the keyboard off), so the list is drawn in there, scrolled by this. [list]'s `close` puts the
 * search back where a tap ends the page (a choice), so it doesn't stay over the next one.
 *
 * [snackbar]: the page's, shown here too while the search covers it (*Undo*).
 */
@Composable
fun ListSearchBar(
    placeholder: String,
    modifier: Modifier = Modifier,
    snackbar: SnackbarHostState? = null,
    /** Open already, searching it (the gallery's pictures). */
    initialQuery: String? = null,
    list: @Composable ColumnScope.(query: String, close: () -> Unit) -> Unit,
) {
    val state = rememberContainedSearchBarState(if (initialQuery != null) SearchBarValue.Expanded else SearchBarValue.Collapsed)
    val text = rememberTextFieldState(initialQuery.orEmpty())
    val scope = rememberCoroutineScope()
    val open = state.currentValue == SearchBarValue.Expanded || state.targetValue == SearchBarValue.Expanded
    // the contained look: open, the bar keeps its round box on the page's own ground
    val colors = SearchBarDefaults.containedColors(state)
    val input: @Composable () -> Unit = { Input(text, state, open, placeholder, colors.inputFieldColors) }
    SearchBar(state, input, modifier.fillMaxWidth().testTag("list-search"), colors = colors)
    // as Settings' own search: every one starts empty
    LaunchedEffect(open) { if (!open) text.clearText() }
    ExpandedFullScreenContainedSearchBar(state, input, colors = colors) {
        Box(Modifier.fillMaxSize().imePadding()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp)
                    .navigationBarsPadding(),
                content = { list(text.text.toString().trim()) { scope.launch { state.animateToCollapsed() } } },
            )
            snackbar?.let { MessageHost(it, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) }
        }
    }
}

@Composable
private fun Input(
    text: TextFieldState,
    state: SearchBarState,
    open: Boolean,
    placeholder: String,
    colors: TextFieldColors,
) {
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val keyboard = LocalSoftwareKeyboardController.current
    SearchBarDefaults.InputField(
        textFieldState = text,
        searchBarState = state,
        // the list has followed every letter already: the key only puts the keyboard away
        onSearch = { keyboard?.hide() },
        placeholder = { Text(placeholder) },
        leadingIcon = {
            if (open) {
                IconButton(onClick = { scope.launch { state.animateToCollapsed() } }) {
                    Icon(painterResource(R.drawable.ds_ic_arrow_back), stringResource(R.string.ds_search_close))
                }
            } else {
                Icon(painterResource(R.drawable.ds_ic_search), contentDescription = null)
            }
        },
        trailingIcon =
            if (open && text.text.isNotEmpty()) {
                {
                    IconButton(onClick = {
                        haptics.confirm()
                        text.clearText()
                    }) { Icon(painterResource(R.drawable.ds_ic_close), stringResource(R.string.ds_search_clear)) }
                }
            } else {
                null
            },
        colors = colors,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
    )
}
