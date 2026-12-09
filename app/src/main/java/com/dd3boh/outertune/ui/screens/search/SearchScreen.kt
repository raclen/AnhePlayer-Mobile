package com.dd3boh.outertune.ui.screens.search

import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.PauseSearchHistoryKey
import com.dd3boh.outertune.db.entities.SearchHistory
import com.dd3boh.outertune.extensions.tabMode
import com.dd3boh.outertune.ui.component.SearchBar
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.ui.utils.songSearchRoute

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchBarContainer(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    Log.v("SearchBarContainer", "SB-1")
    val context = LocalContext.current
    val database = LocalDatabase.current
    val focusManager = LocalFocusManager.current

    val searchBarFocusRequester = remember { FocusRequester() }

    val (query, onQueryChange) = rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue())
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()

    var searchActive by rememberSaveable {
        mutableStateOf(false)
    }
    val onSearchActiveChange: (Boolean) -> Unit = { newActive ->
        searchActive = newActive
        if (!newActive) {
            focusManager.clearFocus()
        }
    }

    val onSearch: (String) -> Unit = {
        if (it.isNotEmpty()) {
            onSearchActiveChange(false)
            navController.navigate(songSearchRoute(it, navBackStackEntry?.arguments?.getString("source")))
            if (context.dataStore[PauseSearchHistoryKey] != true) {
                database.query {
                    insert(SearchHistory(query = it))
                }
            }
        }
    }


    val currentRoute = navBackStackEntry?.destination?.route
    val shouldShowSearchBar = remember(searchActive, currentRoute) {
        searchActive || currentRoute?.startsWith("search") == true
    }

    LaunchedEffect(navBackStackEntry) {
        if (currentRoute?.startsWith("search/") == true) {
            val routeQuery = navBackStackEntry?.arguments?.getString("query").orEmpty()
            onQueryChange(TextFieldValue(routeQuery, TextRange(routeQuery.length)))
        }
        if (currentRoute == "search") {
            searchActive = true
        } else if (searchActive) {
            onSearchActiveChange(false)
        }
        if (currentRoute?.startsWith("search") != true) {
            onQueryChange(TextFieldValue())
        }
    }

    AnimatedVisibility(
        visible = shouldShowSearchBar,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        val searchBarInset = if (!context.tabMode()) {
            WindowInsets.safeDrawing.union(LocalPlayerAwareWindowInsets.current.only(WindowInsetsSides.Start))
        }
        else {
            WindowInsets()
        }
        SearchBar(
            query = query,
            onQueryChange = onQueryChange,
            onSearch = onSearch,
            active = searchActive,
            onActiveChange = onSearchActiveChange,
            scrollBehavior = scrollBehavior,
            placeholder = {
                Text(
                    text = stringResource(
                        if (!searchActive) R.string.search
                        else R.string.search_unified_hint
                    )
                )
            },
            leadingIcon = {
                IconButton(
                    onClick = {
                        when {
                            searchActive -> onSearchActiveChange(false)

                            !searchActive && navBackStackEntry?.destination?.route?.startsWith(
                                "search"
                            ) == true -> {
                                navController.navigateUp()
                            }

                            else -> onSearchActiveChange(true)
                        }
                    },
                ) {
                    Icon(
                        imageVector =
                            if (searchActive || navBackStackEntry?.destination?.route?.startsWith("search") == true) {
                                Icons.AutoMirrored.Rounded.ArrowBack
                            } else {
                                Icons.Rounded.Search
                            },
                        contentDescription = null
                    )
                }
            },
            trailingIcon = {
                if (searchActive && query.text.isNotEmpty()) {
                    IconButton(
                        onClick = { onQueryChange(TextFieldValue("")) }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null
                        )
                    }
                }
            },
            windowInsets = searchBarInset,
            focusRequester = searchBarFocusRequester,
        ) {
            Log.v("SearchBarContainer", "SB-2")
            // 本地与在线已整合到统一搜索结果页，不再提供本地/在线模式切换入口。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
            ) {
                OnlineSearchScreen(
                    query = query.text,
                    onQueryChange = onQueryChange,
                    navController = navController,
                    onSearch = {
                        navController.navigate(songSearchRoute(it, navBackStackEntry?.arguments?.getString("source")))
                        if (context.dataStore[PauseSearchHistoryKey] != true) {
                            database.query {
                                insert(SearchHistory(query = it))
                            }
                        }
                    },
                    onDismiss = { onSearchActiveChange(false) },
                )
            }
        }
    }
}
