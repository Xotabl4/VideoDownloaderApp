package org.xotabl4.ytdlpgui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.xotabl4.ytdlpgui.core.AppUpdate
import org.xotabl4.ytdlpgui.ui.library.LibraryScreen
import org.xotabl4.ytdlpgui.ui.link.LinkScreen
import org.xotabl4.ytdlpgui.ui.settings.SettingsScreen

/** Нижние вкладки: Главная, Загрузки, Настройки. Иконки — один набор Material (векторные). */
enum class MainTab(@StringRes val labelRes: Int, @DrawableRes val iconRes: Int) {
  Home(R.string.nav_home, R.drawable.ic_nav_home),
  Library(R.string.nav_library, R.drawable.ic_nav_downloads),
  Settings(R.string.nav_settings, R.drawable.ic_nav_settings),
}

/** Три экрана в [HorizontalPager]; нижняя панель синхронизирована с текущей страницей. */
@Composable
fun MainNavigation() {
  val pagerState = rememberPagerState(pageCount = { MainTab.entries.size })
  val scope = rememberCoroutineScope()

  Scaffold(
    bottomBar = {
      // Страница читается внутри панели, иначе прокрутка пересобирает весь каркас.
      MainBottomBar(pagerState) { page -> scope.launch { pagerState.animateScrollToPage(page) } }
    },
  ) { innerPadding ->
    HorizontalPager(
      state = pagerState,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
      // Соседняя страница готовится заранее, иначе первый кадр свайпа подвисает.
      beyondViewportPageCount = 1,
    ) { page ->
      when (MainTab.entries[page]) {
        MainTab.Home ->
          LinkScreen(
            onOpenHistory = { scope.launch { pagerState.animateScrollToPage(MainTab.Library.ordinal) } },
          )
        MainTab.Library -> LibraryScreen()
        MainTab.Settings -> SettingsScreen(onBack = {}, showBack = false)
      }
    }
  }
}

@Composable
private fun MainBottomBar(pagerState: PagerState, onSelect: (Int) -> Unit) {
  val hasUpdate by AppUpdate.hasUpdate.collectAsStateWithLifecycle()
  NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
    MainTab.entries.forEach { entry ->
      val selected = pagerState.currentPage == entry.ordinal
      NavigationBarItem(
        selected = selected,
        onClick = { onSelect(entry.ordinal) },
        modifier = Modifier.testTag("tab-${entry.name.lowercase()}"),
        icon = {
          Box {
            Icon(
              painter = painterResource(entry.iconRes),
              contentDescription = null,
              modifier = Modifier.size(24.dp),
            )
            if (entry == MainTab.Settings && hasUpdate) {
              Box(
                modifier =
                  Modifier.align(Alignment.TopEnd)
                    .offset(x = 5.dp, y = (-1).dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error)
              )
            }
          }
        },
        label = { Text(stringResource(entry.labelRes)) },
        colors =
          NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
          ),
      )
    }
  }
}
