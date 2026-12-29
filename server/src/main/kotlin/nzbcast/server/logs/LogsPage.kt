package nzbcast.server.logs

import kotlinx.html.ButtonType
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
import nzbcast.server.settings.page.SettingsHtml

private const val CSS_LOGS_SHELL = "logs-shell"
private const val CSS_HEADER_ACTIONS = "header-actions"
private const val CSS_ACTION_LINK = "action-link"
private const val CSS_ACTION_BUTTON = "action-button"
private const val CSS_ACTION_DANGER = "$CSS_ACTION_BUTTON action-danger"
private const val CSS_LOG_TOOLBAR = "log-toolbar"
private const val CSS_LOG_SEARCH = "log-search"
private const val CSS_LEVEL_FILTERS = "level-filters"
private const val CSS_FILTER_PILL = "filter-pill"
private const val CSS_IS_ACTIVE = "is-active"
private const val CSS_TOOLBAR_ACTIONS = "toolbar-actions"
private const val CSS_TOGGLE_PILL = "toggle-pill"
private const val CSS_LOG_PANEL = "log-panel"
private const val CSS_LOG_LINES = "log-lines"
private const val CSS_LOG_LINE = "log-line"
private const val CSS_LOG_TIME = "log-time"
private const val CSS_LOG_LEVEL = "log-level"
private const val CSS_LOG_TEXT = "log-text"
private const val CSS_LOG_EMPTY = "log-empty"

private const val ID_CLEAR_LOGS = "clear-logs"
private const val ID_LOG_STATUS = "log-status"
private const val ID_LOG_SEARCH = "log-search"
private const val ID_LEVEL_FILTERS = "level-filters"
private const val ID_PAUSE_TAIL = "pause-tail"
private const val ID_TOGGLE_REQUEST_LOGGING = "toggle-request-logging"
private const val ID_LOG_PANEL = "log-panel"
private const val ID_LOG_LINES = "log-lines"
private const val ID_LOG_EMPTY = "log-empty"
private const val ID_LOG_NO_MATCHES = "log-no-matches"

private const val ATTR_DOWNLOAD = "download"
private const val ATTR_DATA_LAST_SEQ = "data-last-seq"
private const val ATTR_DATA_MAX_LINES = "data-max-lines"
private const val ATTR_DATA_LEVEL = "data-level"
private const val ATTR_ARIA_PRESSED = "aria-pressed"
private const val ATTR_TITLE = "title"
private const val ROLE_GROUP = "group"
private const val LEVEL_ALL = "ALL"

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

private val LEVEL_TAGS_JS = LogLevel.entries.joinToString(separator = ", ") { level ->
    "${level.name}: '${level.shortTag()}'"
}

/**
 * Scrollable Canopy-styled HTML viewer for [lines], with live polling, search, level filtering, pause-tail,
 * runtime request-logging toggle, download, and clear controls.
 */
internal fun HTML.logsPage(
    lines: List<LogLine>,
    maxLines: Int,
    requestLoggingEnabled: Boolean,
) {
    val lastSeq = lines.lastOrNull()?.seq ?: -1L
    lang = SettingsHtml.Doc.LANG_EN
    head {
        meta(charset = SettingsHtml.Doc.CHARSET_UTF8)
        meta(
            name = SettingsHtml.Doc.META_VIEWPORT,
            content = SettingsHtml.Doc.VIEWPORT_CONTENT,
        )
        title("NzbCast logs")
        style { unsafe { raw(LOGS_STYLE) } }
    }
    body {
        div(CSS_LOGS_SHELL) {
            header {
                div(SettingsHtml.Css.HEADER_TOP) {
                    h1 { +"NzbCast logs" }
                    div(CSS_HEADER_ACTIONS) {
                        a(
                            href = ROUTE_SETTINGS,
                            classes = CSS_ACTION_LINK,
                        ) { +"Settings" }
                        a(
                            href = ROUTE_LOGS_DOWNLOAD,
                            classes = CSS_ACTION_BUTTON,
                        ) {
                            attributes[ATTR_DOWNLOAD] = LOGS_FILENAME
                            +"Download"
                        }
                        button(
                            classes = CSS_ACTION_DANGER,
                            type = ButtonType.button,
                        ) {
                            id = ID_CLEAR_LOGS
                            +"Clear"
                        }
                    }
                }
                p(SettingsHtml.Css.MUTED) {
                    id = ID_LOG_STATUS
                    +"Updates automatically every 2 seconds."
                }
            }
            div(CSS_LOG_TOOLBAR) {
                input(
                    type = InputType.search,
                    classes = CSS_LOG_SEARCH,
                ) {
                    id = ID_LOG_SEARCH
                    placeholder = "Search logs..."
                    attributes[SettingsHtml.Attr.ARIA_LABEL] = "Search logs"
                    attributes[SettingsHtml.Attr.AUTOCOMPLETE] = SettingsHtml.Attr.AUTOCOMPLETE_OFF
                }
                div(CSS_LEVEL_FILTERS) {
                    id = ID_LEVEL_FILTERS
                    attributes[SettingsHtml.Attr.ROLE] = ROLE_GROUP
                    attributes[SettingsHtml.Attr.ARIA_LABEL] = "Filter by level"
                    for ([value, labelText] in LEVEL_FILTERS) {
                        val isAll = value == LEVEL_ALL
                        button(
                            classes = if (isAll) "$CSS_FILTER_PILL $CSS_IS_ACTIVE" else CSS_FILTER_PILL,
                            type = ButtonType.button,
                        ) {
                            attributes[ATTR_DATA_LEVEL] = value
                            attributes[ATTR_ARIA_PRESSED] = isAll.toString()
                            +labelText
                        }
                    }
                }
                div(CSS_TOOLBAR_ACTIONS) {
                    button(
                        classes = CSS_ACTION_BUTTON,
                        type = ButtonType.button,
                    ) {
                        id = ID_PAUSE_TAIL
                        +"Pause"
                    }
                    label(CSS_TOGGLE_PILL) {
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
            main(CSS_LOG_PANEL) {
                id = ID_LOG_PANEL
                attributes[ATTR_DATA_LAST_SEQ] = lastSeq.toString()
                attributes[ATTR_DATA_MAX_LINES] = maxLines.toString()
                div(CSS_LOG_LINES) {
                    id = ID_LOG_LINES
                    for (line in lines) {
                        div(CSS_LOG_LINE) {
                            attributes[ATTR_DATA_LEVEL] = line.level.name
                            span(CSS_LOG_TIME) { +line.time }
                            span(CSS_LOG_LEVEL) { +line.level.shortTag() }
                            span(CSS_LOG_TEXT) { +line.text }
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
        script { unsafe { raw(LOGS_SCRIPT) } }
    }
}

private val LOGS_STYLE = """
    :root {
      --ground: #1f2e25;
      --raised: #2b3b31;
      --field: #18241d;
      --line: #3d5044;
      --accent: #e0b45e;
      --text: #f2ebdd;
      --muted: #a9b5a0;
      --error: #ffb4ab;
      --error-background: #3b2022;
      --error-line: #b45d5d;
    }
    * { box-sizing: border-box; }
    html, body {
      height: 100%;
      margin: 0;
      font: 16px/1.45 system-ui, -apple-system, sans-serif;
      background: var(--ground);
      color: var(--text);
    }
    .logs-shell {
      display: flex;
      flex-direction: column;
      height: 100vh;
      max-width: 72rem;
      margin: 0 auto;
      padding: 1.5rem 1.25rem 1.25rem;
      gap: .9rem;
    }
    header { flex: 0 0 auto; }
    .header-top {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: .75rem 1.5rem;
    }
    h1 { margin: 0; font-size: 1.85rem; letter-spacing: -.01em; }
    .muted { margin: .3rem 0 0; color: var(--muted); font-size: .9rem; }
    .header-actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: .65rem;
    }
    .action-link {
      color: var(--accent);
      font-size: .9rem;
      text-underline-offset: 2px;
      margin-right: .35rem;
    }
    .action-button {
      display: inline-flex;
      align-items: center;
      padding: .38rem .85rem;
      font: inherit;
      font-size: .85rem;
      font-weight: 600;
      text-decoration: none;
      border-radius: 999px;
      border: 1px solid var(--accent);
      background: transparent;
      color: var(--accent);
      cursor: pointer;
    }
    .action-button:hover:not(:disabled) { background: rgba(224, 180, 94, 0.14); }
    .action-button:disabled { opacity: .45; cursor: not-allowed; }
    .action-button.is-active { background: var(--accent); color: var(--field); }
    .action-danger { color: var(--error); border-color: var(--error-line); }
    .action-danger:hover:not(:disabled) { background: var(--error-background); }
    .log-toolbar {
      flex: 0 0 auto;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: .6rem .85rem;
    }
    .log-search {
      flex: 1 1 14rem;
      min-width: 10rem;
      padding: .42rem .75rem;
      font: inherit;
      font-size: .9rem;
      color: var(--text);
      background: var(--field);
      border: 1px solid var(--line);
      border-radius: 8px;
    }
    .log-search:focus { outline: 1px solid var(--accent); border-color: var(--accent); }
    .level-filters {
      display: flex;
      flex-wrap: wrap;
      gap: .35rem;
    }
    .filter-pill {
      padding: .32rem .7rem;
      font: inherit;
      font-size: .82rem;
      font-weight: 600;
      color: var(--muted);
      background: var(--raised);
      border: 1px solid var(--line);
      border-radius: 999px;
      cursor: pointer;
    }
    .filter-pill:hover { border-color: var(--accent); color: var(--text); }
    .filter-pill.is-active {
      background: var(--accent);
      border-color: var(--accent);
      color: var(--field);
    }
    .toolbar-actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: .6rem;
      margin-left: auto;
    }
    .toggle-pill {
      display: inline-flex;
      align-items: center;
      gap: .45rem;
      padding: .35rem .75rem;
      font-size: .85rem;
      font-weight: 600;
      color: var(--text);
      background: var(--raised);
      border: 1px solid var(--line);
      border-radius: 999px;
      cursor: pointer;
      user-select: none;
    }
    .toggle-pill input { accent-color: var(--accent); margin: 0; cursor: pointer; }
    .log-panel {
      flex: 1 1 auto;
      min-height: 0;
      overflow: auto;
      padding: .9rem 1rem;
      border: 1px solid var(--line);
      border-radius: 12px;
      background: var(--field);
      font: 13.5px/1.5 ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
    }
    .log-lines {
      display: flex;
      flex-direction: column;
      gap: .15rem;
    }
    .log-line {
      display: flex;
      gap: .75rem;
      align-items: baseline;
    }
    .log-time {
      flex: 0 0 auto;
      color: var(--muted);
      user-select: none;
    }
    .log-level {
      flex: 0 0 2.6rem;
      font-size: .78rem;
      font-weight: 700;
      color: var(--muted);
      user-select: none;
    }
    .log-text {
      flex: 1 1 auto;
      min-width: 0;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .log-line[data-level="ERROR"] .log-level,
    .log-line[data-level="ERROR"] .log-text { color: var(--error); }
    .log-line[data-level="WARN"] .log-level,
    .log-line[data-level="WARN"] .log-text { color: var(--accent); }
    .log-line[data-level="HTTP"] .log-text { color: var(--muted); }
    .log-empty {
      margin: 0;
      color: var(--muted);
    }
    [hidden] { display: none !important; }
""".trimIndent()

private val LOGS_SCRIPT = """
(function () {
  var POLL_MS = 2000;
  var BOTTOM_THRESHOLD_PX = 40;
  var LEVEL_TAGS = { $LEVEL_TAGS_JS };

  var panel = document.getElementById('$ID_LOG_PANEL');
  var linesElement = document.getElementById('$ID_LOG_LINES');
  var emptyElement = document.getElementById('$ID_LOG_EMPTY');
  var noMatchesElement = document.getElementById('$ID_LOG_NO_MATCHES');
  var statusElement = document.getElementById('$ID_LOG_STATUS');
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
    return panel.scrollHeight - panel.scrollTop - panel.clientHeight <= BOTTOM_THRESHOLD_PX;
  }

  function scrollToBottom() {
    panel.scrollTop = panel.scrollHeight;
  }

  function rowSearchText(row) {
    var time = row.querySelector('.$CSS_LOG_TIME');
    var text = row.querySelector('.$CSS_LOG_TEXT');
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

  function updateStatus() {
    if (!statusElement) return;
    if (disconnected) {
      statusElement.textContent = isFiltered()
        ? 'Showing ' + visibleCount + ' of ' + totalCount + ' lines. Disconnected. Retrying...'
        : 'Disconnected. Retrying...';
      return;
    }
    if (statusOverride) {
      statusElement.textContent = statusOverride;
      return;
    }
    var base = paused ? 'Paused.' : 'Updates automatically every 2 seconds.';
    if (isFiltered()) {
      statusElement.textContent = 'Showing ' + visibleCount + ' of ' + totalCount + ' lines. ' + base;
    } else {
      statusElement.textContent = base;
    }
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
    row.className = '$CSS_LOG_LINE';
    row.dataset.level = level;
    var time = document.createElement('span');
    time.className = '$CSS_LOG_TIME';
    time.textContent = line.time || '';
    var badge = document.createElement('span');
    badge.className = '$CSS_LOG_LEVEL';
    badge.textContent = LEVEL_TAGS[level] || level;
    var text = document.createElement('span');
    text.className = '$CSS_LOG_TEXT';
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
        item.classList.toggle('$CSS_IS_ACTIVE', selected);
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
