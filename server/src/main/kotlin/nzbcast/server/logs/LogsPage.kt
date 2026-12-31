package nzbcast.server.logs

import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.h1
import kotlinx.html.head
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.lang
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.p
import kotlinx.html.script
import kotlinx.html.span
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.unsafe
import nzbcast.server.settings.ROUTE_LOGS
import nzbcast.server.settings.ROUTE_SETTINGS
import nzbcast.server.settings.page.SETTINGS_STYLE
import nzbcast.server.settings.page.SettingsHtml

private const val CSS_LOGS_SHELL = "logs-shell"
private const val CSS_LOGS_STATUS_ROW = "logs-status-row"
private const val CSS_STREAM_BADGE = "stream-badge"
private const val CSS_IS_PAUSED = "is-paused"
private const val CSS_IS_ERROR = "is-error"
private const val CSS_IS_WARN = "is-warn"
private const val CSS_IS_HTTP = "is-http"
private const val CSS_IS_ACTIVE = "is-active"
private const val CSS_LOG_TOOLBAR = "log-toolbar"
private const val CSS_LOG_SEARCH = "log-search"
private const val CSS_FILTER_GROUP = "filter-group"
private const val CSS_FILTER_PILL = "filter-pill"
private const val CSS_LOG_CONSOLE = "log-console"
private const val CSS_LOG_CONSOLE_BAR = "log-console-bar"
private const val CSS_LOG_ROWS = "log-rows"
private const val CSS_LOG_ROW = "log-row"
private const val CSS_LOG_TIME = "log-time"
private const val CSS_LOG_LEVEL = "log-level"
private const val CSS_LOG_MSG = "log-msg"
private const val CSS_LOG_EMPTY = "log-empty"

private const val ID_STREAM_BADGE = "stream-badge"
private const val ID_STREAM_BADGE_LABEL = "stream-badge-label"
private const val ID_CLEAR_LOGS = "clear-logs"
private const val ID_LOG_STATUS = "log-status"
private const val ID_LOG_SEARCH = "log-search"
private const val ID_LEVEL_FILTERS = "level-filters"
private const val ID_PAUSE_TAIL = "pause-tail"
private const val ID_TOGGLE_REQUEST_LOGGING = "toggle-request-logging"
private const val ID_LOG_PANEL = "log-panel"
private const val ID_LOG_LINES = "log-lines"
private const val ID_VISIBLE_COUNT = "visible-count"
private const val ID_LOG_EMPTY = "log-empty"
private const val ID_LOG_NO_MATCHES = "log-no-matches"

private const val ATTR_DOWNLOAD = "download"
private const val ATTR_DATA_LAST_SEQ = "data-last-seq"
private const val ATTR_DATA_MAX_LINES = "data-max-lines"
private const val ATTR_DATA_LEVEL = "data-level"
private const val ATTR_ARIA_PRESSED = "aria-pressed"
private const val ATTR_TITLE = "title"
private const val LEVEL_ALL = "ALL"
private const val BADGE_LIVE_TEXT = "Live \u00B7 2s"

private const val SEARCH_ICON_SVG =
    """<svg class="log-search-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" """ +
        """aria-hidden="true"><circle cx="11" cy="11" r="7"></circle><path d="M21 21l-4.35-4.35"></path></svg>"""

private val LEVEL_FILTERS = listOf(
    LEVEL_ALL to "All",
    LogLevel.ERROR.name to "Errors",
    LogLevel.WARN.name to "Warnings",
    LogLevel.INFO.name to "Info",
    LogLevel.HTTP.name to "HTTP",
)

private fun LogLevel.shortTag(): String = when (this) {
    LogLevel.ERROR -> "ERR"
    LogLevel.WARN -> "WRN"
    LogLevel.INFO -> "INF"
    LogLevel.HTTP -> "HTTP"
}

private fun LogLevel.rowClasses(): String = when (this) {
    LogLevel.ERROR -> "$CSS_LOG_ROW $CSS_IS_ERROR"
    LogLevel.WARN -> "$CSS_LOG_ROW $CSS_IS_WARN"
    LogLevel.HTTP -> "$CSS_LOG_ROW $CSS_IS_HTTP"
    LogLevel.INFO -> CSS_LOG_ROW
}

private val LEVEL_TAGS_JS = LogLevel.entries.joinToString(separator = ", ") { level ->
    "${level.name}: '${level.shortTag()}'"
}

private val ROW_CLASSES_JS = LogLevel.entries.joinToString(separator = ", ") { level ->
    "${level.name}: '${level.rowClasses()}'"
}

private fun formatEntryCount(count: Int): String =
    if (count == 1) "Showing 1 entry" else "Showing $count entries"

/**
 * Scrollable Midnight Obsidian & Broadcast Teal HTML log console for [lines], with live polling, search,
 * level filtering, pause-tail, runtime request-logging toggle, download, and clear controls.
 */
internal fun HTML.logsPage(
    lines: List<LogLine>,
    maxLines: Int,
    requestLoggingEnabled: Boolean,
) {
    lang = SettingsHtml.Doc.LANG_EN
    head {
        meta(charset = SettingsHtml.Doc.CHARSET_UTF8)
        meta(
            name = SettingsHtml.Doc.META_VIEWPORT,
            content = SettingsHtml.Doc.VIEWPORT_CONTENT,
        )
        title("NzbCast logs")
        style { unsafe { raw(SETTINGS_STYLE) } }
    }
    body {
        main(CSS_LOGS_SHELL) {
            header(SettingsHtml.Css.PAGE_HEADER) {
                div(SettingsHtml.Css.HEADER_TOP) {
                    div {
                        h1 { +"NzbCast logs" }
                        logsStatusRow()
                    }
                    div(SettingsHtml.Css.HEADER_LINKS) {
                        logsHeaderActions(includeSettingsLink = true)
                    }
                }
            }
            logsConsole(
                lines = lines,
                maxLines = maxLines,
                requestLoggingEnabled = requestLoggingEnabled,
            )
        }
        script { unsafe { raw(LOGS_SCRIPT) } }
    }
}

internal fun FlowContent.logsStatusRow() = liveStatusRow(
    badgeId = ID_STREAM_BADGE,
    labelId = ID_STREAM_BADGE_LABEL,
    statusId = ID_LOG_STATUS,
    statusText = "Updates automatically every 2 seconds.",
)

/** The "Live" badge of a card that polls, with a line of status text its script keeps current. */
internal fun FlowContent.liveStatusRow(
    badgeId: String,
    labelId: String,
    statusId: String,
    statusText: String,
) {
    div("${SettingsHtml.Css.INLINE_ACTIONS} $CSS_LOGS_STATUS_ROW") {
        span(CSS_STREAM_BADGE) {
            id = badgeId
            span(SettingsHtml.Css.STATUS_DOT) {}
            span {
                id = labelId
                +BADGE_LIVE_TEXT
            }
        }
        p(SettingsHtml.Css.MUTED) {
            id = statusId
            +statusText
        }
    }
}

internal fun FlowContent.logsHeaderActions(
    includeSettingsLink: Boolean = false,
    includeFullScreenLink: Boolean = false,
) {
    if (includeSettingsLink) {
        a(
            href = ROUTE_SETTINGS,
            classes = "${SettingsHtml.Css.BUTTON_SECONDARY} ${SettingsHtml.Css.BUTTON_LINK}",
        ) { +"Settings" }
    }
    if (includeFullScreenLink) {
        a(
            href = ROUTE_LOGS,
            classes = "${SettingsHtml.Css.BUTTON_SECONDARY} ${SettingsHtml.Css.BUTTON_LINK}",
        ) { +"Full screen" }
    }
    a(
        href = ROUTE_LOGS_DOWNLOAD,
        classes = "${SettingsHtml.Css.BUTTON_ACCENT} ${SettingsHtml.Css.BUTTON_LINK}",
    ) {
        attributes[ATTR_DOWNLOAD] = LOGS_FILENAME
        +"Download"
    }
    button(
        classes = SettingsHtml.Css.BUTTON_DANGER,
        type = ButtonType.button,
    ) {
        id = ID_CLEAR_LOGS
        +"Clear"
    }
}

internal fun FlowContent.logsConsole(
    lines: List<LogLine>,
    maxLines: Int,
    requestLoggingEnabled: Boolean,
) {
    val lastSeq = lines.lastOrNull()?.seq ?: -1L
    div(CSS_LOG_TOOLBAR) {
        div(CSS_LOG_SEARCH) {
            unsafe { raw(SEARCH_ICON_SVG) }
            input(type = InputType.search) {
                id = ID_LOG_SEARCH
                placeholder = "Search logs (title, release, server, status)..."
                attributes[SettingsHtml.Attr.ARIA_LABEL] = "Search logs"
                attributes[SettingsHtml.Attr.AUTOCOMPLETE] = SettingsHtml.Attr.AUTOCOMPLETE_OFF
            }
        }
        div(CSS_FILTER_GROUP) {
            id = ID_LEVEL_FILTERS
            attributes[SettingsHtml.Attr.ROLE] = SettingsHtml.Role.GROUP
            attributes[SettingsHtml.Attr.ARIA_LABEL] = "Filter by level"
            for ([value, labelText] in LEVEL_FILTERS) {
                val isAll = value == LEVEL_ALL
                val pillClasses = if (isAll) {
                    "$CSS_FILTER_PILL ${SettingsHtml.Css.ACTIVE}"
                } else {
                    CSS_FILTER_PILL
                }
                button(
                    classes = pillClasses,
                    type = ButtonType.button,
                ) {
                    attributes[ATTR_DATA_LEVEL] = value
                    attributes[ATTR_ARIA_PRESSED] = isAll.toString()
                    +labelText
                }
            }
        }
        div(SettingsHtml.Css.INLINE_ACTIONS) {
            button(
                classes = SettingsHtml.Css.BUTTON_ACCENT,
                type = ButtonType.button,
            ) {
                id = ID_PAUSE_TAIL
                +"Pause"
            }
            label(SettingsHtml.Css.CHECKBOX_ROW) {
                attributes[ATTR_TITLE] =
                    "Log every HTTP request until settings reload or server restart"
                input(type = InputType.checkBox) {
                    id = ID_TOGGLE_REQUEST_LOGGING
                    attributes[SettingsHtml.Attr.AUTOCOMPLETE] = SettingsHtml.Attr.AUTOCOMPLETE_OFF
                    checked = requestLoggingEnabled
                }
                span { +"Log requests" }
            }
        }
    }
    div(CSS_LOG_CONSOLE) {
        id = ID_LOG_PANEL
        attributes[ATTR_DATA_LAST_SEQ] = lastSeq.toString()
        attributes[ATTR_DATA_MAX_LINES] = maxLines.toString()
        div(CSS_LOG_CONSOLE_BAR) {
            span { +"STREAM OUTPUT" }
            span {
                id = ID_VISIBLE_COUNT
                +formatEntryCount(lines.size)
            }
        }
        div(CSS_LOG_ROWS) {
            id = ID_LOG_LINES
            for (line in lines) {
                div(line.level.rowClasses()) {
                    attributes[ATTR_DATA_LEVEL] = line.level.name
                    span(CSS_LOG_TIME) { +line.time }
                    span(CSS_LOG_LEVEL) { +line.level.shortTag() }
                    span(CSS_LOG_MSG) { +line.text }
                }
            }
        }
        p(CSS_LOG_EMPTY) {
            id = ID_LOG_EMPTY
            if (lines.isNotEmpty()) attributes[SettingsHtml.Attr.HIDDEN] = ""
            +"No log lines yet."
        }
        p(CSS_LOG_EMPTY) {
            id = ID_LOG_NO_MATCHES
            attributes[SettingsHtml.Attr.HIDDEN] = ""
            +"No lines match the current filter."
        }
    }
}

internal val LOGS_SCRIPT = """
(function () {
  var POLL_MS = 2000;
  var BOTTOM_THRESHOLD_PX = 40;
  var LEVEL_TAGS = { $LEVEL_TAGS_JS };
  var ROW_CLASSES = { $ROW_CLASSES_JS };

  var panel = document.getElementById('$ID_LOG_PANEL');
  var linesElement = document.getElementById('$ID_LOG_LINES');
  var emptyElement = document.getElementById('$ID_LOG_EMPTY');
  var noMatchesElement = document.getElementById('$ID_LOG_NO_MATCHES');
  var statusElement = document.getElementById('$ID_LOG_STATUS');
  var streamBadge = document.getElementById('$ID_STREAM_BADGE');
  var streamBadgeLabel = document.getElementById('$ID_STREAM_BADGE_LABEL');
  var visibleCountElement = document.getElementById('$ID_VISIBLE_COUNT');
  var clearButton = document.getElementById('$ID_CLEAR_LOGS');
  var searchInput = document.getElementById('$ID_LOG_SEARCH');
  var levelFilters = document.getElementById('$ID_LEVEL_FILTERS');
  var pauseButton = document.getElementById('$ID_PAUSE_TAIL');
  var requestLoggingToggle = document.getElementById('$ID_TOGGLE_REQUEST_LOGGING');
  if (!panel || !linesElement) return;

  var lastSeq = parseInt(panel.dataset.lastSeq || '-1', 10);
  if (isNaN(lastSeq)) lastSeq = -1;
  var maxLines = parseInt(panel.dataset.maxLines, 10);
  var polling = false;
  var pollGeneration = 0;
  var paused = false;
  var disconnected = false;
  var statusOverride = null;
  var activeLevel = '$LEVEL_ALL';
  var searchQuery = '';
  var totalCount = linesElement.children.length;
  var visibleCount = totalCount;

  function isFiltered() {
    return activeLevel !== '$LEVEL_ALL' || searchQuery.length > 0;
  }

  function isNearBottom() {
    return linesElement.scrollHeight - linesElement.scrollTop - linesElement.clientHeight <= BOTTOM_THRESHOLD_PX;
  }

  function scrollToBottom() {
    linesElement.scrollTop = linesElement.scrollHeight;
  }

  function rowSearchText(row) {
    var time = row.querySelector('.$CSS_LOG_TIME');
    var text = row.querySelector('.$CSS_LOG_MSG');
    return ((time ? time.textContent : '') + ' ' + (text ? text.textContent : '')).toLowerCase();
  }

  function matchesFilter(row) {
    if (activeLevel !== '$LEVEL_ALL' && row.dataset.level !== activeLevel) return false;
    if (searchQuery.length === 0) return true;
    return rowSearchText(row).indexOf(searchQuery) !== -1;
  }

  function updateEmptyStates() {
    if (emptyElement) emptyElement.hidden = totalCount > 0;
    if (noMatchesElement) noMatchesElement.hidden = totalCount === 0 || visibleCount > 0;
  }

  function updateVisibleCount() {
    if (!visibleCountElement) return;
    if (isFiltered()) {
      visibleCountElement.textContent = 'Showing ' + visibleCount + ' of ' + totalCount + ' entries';
    } else {
      visibleCountElement.textContent = visibleCount === 1
        ? 'Showing 1 entry'
        : 'Showing ' + visibleCount + ' entries';
    }
  }

  function updateStreamBadge() {
    if (!streamBadge || !streamBadgeLabel) return;
    streamBadge.classList.toggle('$CSS_IS_ERROR', disconnected);
    streamBadge.classList.toggle('$CSS_IS_PAUSED', !disconnected && paused);
    if (disconnected) {
      streamBadgeLabel.textContent = 'Disconnected';
    } else if (paused) {
      streamBadgeLabel.textContent = 'Paused';
    } else {
      streamBadgeLabel.textContent = '$BADGE_LIVE_TEXT';
    }
  }

  function updateStatus() {
    updateVisibleCount();
    updateStreamBadge();
    if (!statusElement) return;
    if (disconnected) {
      statusElement.textContent = 'Disconnected. Retrying...';
      return;
    }
    if (statusOverride) {
      statusElement.textContent = statusOverride;
      return;
    }
    statusElement.textContent = paused ? 'Paused.' : 'Updates automatically every 2 seconds.';
  }

  function applyFilter() {
    var follow = !paused && isNearBottom();
    visibleCount = 0;
    var rows = linesElement.children;
    for (var i = 0; i < rows.length; i++) {
      var row = rows[i];
      var visible = matchesFilter(row);
      row.hidden = !visible;
      if (visible) visibleCount++;
    }
    updateEmptyStates();
    updateStatus();
    if (follow) scrollToBottom();
  }

  function buildRow(line) {
    var level = line.level || '${LogLevel.INFO.name}';
    var row = document.createElement('div');
    row.className = ROW_CLASSES[level] || '$CSS_LOG_ROW';
    row.dataset.level = level;
    var time = document.createElement('span');
    time.className = '$CSS_LOG_TIME';
    time.textContent = line.time || '';
    var badge = document.createElement('span');
    badge.className = '$CSS_LOG_LEVEL';
    badge.textContent = LEVEL_TAGS[level] || level;
    var text = document.createElement('span');
    text.className = '$CSS_LOG_MSG';
    text.textContent = line.text || '';
    row.appendChild(time);
    row.appendChild(badge);
    row.appendChild(text);
    return row;
  }

  function trimExcessRows() {
    while (totalCount > maxLines && linesElement.firstElementChild) {
      var oldest = linesElement.firstElementChild;
      if (!oldest.hidden) visibleCount--;
      linesElement.removeChild(oldest);
      totalCount--;
    }
  }

  function appendLines(lines) {
    if (!Array.isArray(lines) || lines.length === 0) return;
    var follow = !paused && isNearBottom();
    if (typeof lines[0].seq === 'number' && lines[0].seq <= lastSeq) {
      linesElement.innerHTML = '';
      totalCount = 0;
      visibleCount = 0;
      lastSeq = -1;
    }
    var fragment = document.createDocumentFragment();
    lines.forEach(function (line) {
      var row = buildRow(line);
      var visible = matchesFilter(row);
      row.hidden = !visible;
      totalCount++;
      if (visible) visibleCount++;
      fragment.appendChild(row);
      if (typeof line.seq === 'number' && line.seq > lastSeq) {
        lastSeq = line.seq;
      }
    });
    linesElement.appendChild(fragment);
    trimExcessRows();
    updateEmptyStates();
    updateStatus();
    if (follow) scrollToBottom();
  }

  function poll() {
    if (polling || paused) return;
    polling = true;
    var generation = pollGeneration;
    fetch('$ROUTE_LOGS?$QUERY_AFTER=' + encodeURIComponent(String(lastSeq)), {
      method: 'GET',
      cache: 'no-store',
      headers: { 'Accept': '${SettingsHtml.Doc.MIME_JSON}' }
    })
      .then(function (response) {
        if (!response.ok) throw new Error('HTTP ' + response.status);
        return response.json();
      })
      .then(function (lines) {
        if (generation !== pollGeneration || paused) return;
        disconnected = false;
        appendLines(lines);
        updateStatus();
      })
      .catch(function () {
        if (generation !== pollGeneration || paused) return;
        disconnected = true;
        updateStatus();
      })
      .finally(function () {
        polling = false;
      });
  }

  if (searchInput) {
    searchInput.addEventListener('input', function () {
      searchQuery = searchInput.value.trim().toLowerCase();
      statusOverride = null;
      applyFilter();
    });
    searchInput.addEventListener('keydown', function (event) {
      if (event.key === 'Escape' && searchInput.value.length > 0) {
        searchInput.value = '';
        searchQuery = '';
        statusOverride = null;
        applyFilter();
      }
    });
  }

  if (levelFilters) {
    levelFilters.addEventListener('click', function (event) {
      var button = event.target.closest('button[data-level]');
      if (!button) return;
      activeLevel = button.dataset.level || '$LEVEL_ALL';
      var buttons = levelFilters.querySelectorAll('button[data-level]');
      buttons.forEach(function (item) {
        var selected = item === button;
        item.classList.toggle('${SettingsHtml.Css.ACTIVE}', selected);
        item.setAttribute('$ATTR_ARIA_PRESSED', String(selected));
      });
      statusOverride = null;
      applyFilter();
    });
  }

  if (pauseButton) {
    pauseButton.addEventListener('click', function () {
      paused = !paused;
      if (paused) {
        pollGeneration++;
        disconnected = false;
      }
      pauseButton.textContent = paused ? 'Resume' : 'Pause';
      pauseButton.classList.toggle('$CSS_IS_ACTIVE', paused);
      statusOverride = null;
      updateStatus();
      if (!paused) {
        scrollToBottom();
        poll();
      }
    });
  }

  if (requestLoggingToggle) {
    requestLoggingToggle.addEventListener('change', function () {
      var desired = requestLoggingToggle.checked;
      requestLoggingToggle.disabled = true;
      statusOverride = null;
      fetch('$ROUTE_LOGS_REQUEST_LOGGING', {
        method: 'POST',
        headers: {
          'Content-Type': '${SettingsHtml.Doc.MIME_JSON}',
          'Accept': '${SettingsHtml.Doc.MIME_JSON}'
        },
        body: JSON.stringify({ enabled: desired })
      })
        .then(function (response) {
          if (!response.ok) throw new Error('HTTP ' + response.status);
          return response.json();
        })
        .then(function (state) {
          requestLoggingToggle.checked = Boolean(state && state.enabled);
          updateStatus();
        })
        .catch(function () {
          requestLoggingToggle.checked = !desired;
          statusOverride = 'Could not update request logging.';
          updateStatus();
        })
        .finally(function () {
          requestLoggingToggle.disabled = false;
        });
    });
  }

  if (clearButton) {
    clearButton.addEventListener('click', function () {
      clearButton.disabled = true;
      pollGeneration++;
      fetch('$ROUTE_LOGS', { method: 'DELETE' })
        .then(function (response) {
          if (!response.ok) throw new Error('HTTP ' + response.status);
          pollGeneration++;
          linesElement.innerHTML = '';
          totalCount = 0;
          visibleCount = 0;
          statusOverride = null;
          updateEmptyStates();
          updateStatus();
        })
        .catch(function () {
          statusOverride = 'Could not clear logs.';
          updateStatus();
        })
        .finally(function () {
          clearButton.disabled = false;
        });
    });
  }

  scrollToBottom();
  window.setInterval(poll, POLL_MS);
})();
""".trimIndent()
