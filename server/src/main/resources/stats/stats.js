/**
 * Mirrors ServerRuntimeStats.kt.
 * @typedef {object} ServerRuntimeStats
 * @property {number} uptimeSeconds
 * @property {number} heapUsedBytes
 * @property {number} heapMaxBytes
 * @property {number} activeStreamCount
 * @property {number} aggregateBytesPerSecond
 */

/**
 * Mirrors ActivityHistory.kt.
 * @typedef {object} ActivityHistory
 * @property {number} intervalSeconds
 * @property {number[]} usenetBytesPerSecond
 * @property {number[]} streamBytesPerSecond
 */

/**
 * Mirrors StreamStats.kt.
 * @typedef {object} StreamStats
 * @property {string} targetLabel
 * @property {string} releaseName
 * @property {number} sizeBytes
 * @property {number} bytesServed
 * @property {number} bytesPerSecond
 * @property {number} startedAtEpochMs
 * @property {number} lastActivityEpochMs
 * @property {boolean} active
 */

/**
 * Mirrors PlaybackStats.kt.
 * @typedef {object} PlaybackStats
 * @property {number} openedCount
 * @property {number} failedCount
 * @property {number} deadReleasesSkipped
 * @property {number} averageOpenMs
 * @property {StreamStats[]} recentStreams
 */

/**
 * Mirrors UsenetPoolStats.kt.
 * @typedef {object} UsenetPoolStats
 * @property {string} label
 * @property {string} host
 * @property {number} openConnections
 * @property {number} activeConnections
 * @property {number} maxConnections
 * @property {number} articles
 * @property {number} bytes
 * @property {number} articlesSinceStart
 * @property {number} bytesSinceStart
 * @property {number} bytesPerSecond
 * @property {number[]} bytesPerSecondHistory
 * @property {number | null} [quotaGb]
 * @property {boolean} quotaReached
 */

/**
 * Mirrors IndexerStats.kt.
 * @typedef {object} IndexerStats
 * @property {number} slot
 * @property {string} name
 * @property {number} queries
 * @property {number} failures
 * @property {number} averageLatencyMs
 * @property {'WORKING' | 'FAILED' | 'UNCHECKED'} health
 * @property {string | null} [failureReason]
 */

/**
 * Mirrors SearchStats.kt.
 * @typedef {object} SearchStats
 * @property {number} totalRequests
 * @property {number} cacheHits
 * @property {IndexerStats[]} indexers
 */

/**
 * Mirrors LibraryStats.kt.
 * @typedef {object} LibraryStats
 * @property {number} failedReleases
 * @property {number} unavailableTitles
 * @property {number} hiddenTitles
 * @property {number} releaseGroupLocks
 * @property {number} trackSelections
 * @property {number} myListCount
 * @property {number} continueWatchingCount
 */

/**
 * Mirrors ServerStatsSnapshot.kt.
 * @typedef {object} ServerStatsSnapshot
 * @property {ServerRuntimeStats} runtime
 * @property {ActivityHistory} activity
 * @property {PlaybackStats} playback
 * @property {UsenetPoolStats[]} usenetPools
 * @property {SearchStats} search
 * @property {LibraryStats} library
 */

(() => {
  const POLL_MS = 2000;
  const REQUEST_TIMEOUT_MS = 10000;
  const SVG_NS = 'http://www.w3.org/2000/svg';
  const META_SEPARATOR = ' \u00B7 ';

  const SECONDS_PER_MINUTE = 60;
  const SECONDS_PER_HOUR = 3600;
  const SECONDS_PER_DAY = 86400;
  const MILLIS_PER_SECOND = 1000;

  // Chart geometry and scale must match StatsChartSvg.kt.
  const MAIN_CHART_WIDTH = 600;
  const MAIN_CHART_HEIGHT = 128;
  const MAIN_CHART_PAD_TOP = 6;
  const MAIN_CHART_PAD_BOTTOM = 4;

  const SPARKLINE_WIDTH = 240;
  const SPARKLINE_HEIGHT = 36;
  const SPARKLINE_PAD_TOP = 4;
  const SPARKLINE_PAD_BOTTOM = 3;

  const IDLE_SCALE_BYTES_PER_SECOND = 1000000;
  const MIN_ACTIVE_SCALE_BYTES_PER_SECOND = 10000;

  // Decimal units, matching formatBlockBytes in BlockUsage.kt.
  const KB = 1000;
  const MB = KB * 1000;
  const GB = MB * 1000;

  const panel = document.getElementById('stats-panel');
  if (!panel) return;

  const statsUrl = panel.dataset.statsUrl;
  if (!statsUrl) return;

  const badge = document.getElementById('stats-badge');
  const badgeLabel = document.getElementById('stats-badge-label');
  const liveLabel = (badgeLabel && badgeLabel.textContent) || 'Live';
  const runtimeElement = document.getElementById('stats-runtime');
  const pauseButton = document.getElementById('stats-pause');
  const summaryStreamsValue = document.getElementById('stats-summary-streams-value');
  const summaryStreamsSub = document.getElementById('stats-summary-streams-sub');
  const summaryNntpValue = document.getElementById('stats-summary-nntp-value');
  const summaryNntpSub = document.getElementById('stats-summary-nntp-sub');
  const summaryBytesValue = document.getElementById('stats-summary-bytes-value');
  const summaryBytesSub = document.getElementById('stats-summary-bytes-sub');
  const summarySearchValue = document.getElementById('stats-summary-search-value');
  const summarySearchSub = document.getElementById('stats-summary-search-sub');
  const chartUsenetRate = document.getElementById('stats-chart-usenet-rate');
  const chartStreamRate = document.getElementById('stats-chart-stream-rate');
  const chartScale = document.getElementById('stats-chart-scale');
  const chartUsenetArea = document.getElementById('stats-chart-usenet-area');
  const chartUsenetLine = document.getElementById('stats-chart-usenet-line');
  const chartStreamLine = document.getElementById('stats-chart-stream-line');
  const poolsElement = document.getElementById('stats-pools');
  const streamsElement = document.getElementById('stats-streams');
  const indexersElement = document.getElementById('stats-indexers');
  const libraryElement = document.getElementById('stats-library');

  let paused = false;
  let disconnected = false;
  let polling = false;
  let pollGeneration = 0;

  /**
   * @param {number} bytes
   * @returns {string}
   */
  function formatBytes(bytes) {
    if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
    if (bytes >= GB) return (bytes / GB).toFixed(2) + ' GB';
    if (bytes >= MB) return (bytes / MB).toFixed(1) + ' MB';
    if (bytes >= KB) return (bytes / KB).toFixed(1) + ' KB';
    return Math.round(bytes) + ' B';
  }

  /**
   * @param {number} bytesPerSecond
   * @returns {string}
   */
  function formatSpeed(bytesPerSecond) {
    return formatBytes(bytesPerSecond) + '/s';
  }

  /**
   * @param {number} count
   * @param {string} singular
   * @param {string} [plural]
   * @returns {string}
   */
  function formatCount(count, singular, plural) {
    const label = count === 1 ? singular : (plural || singular + 's');
    return count + ' ' + label;
  }

  /**
   * @param {number} totalSeconds
   * @returns {string}
   */
  function formatUptime(totalSeconds) {
    const safe = Math.max(0, Math.floor(totalSeconds));
    const days = Math.floor(safe / SECONDS_PER_DAY);
    const hours = Math.floor((safe % SECONDS_PER_DAY) / SECONDS_PER_HOUR);
    const minutes = Math.floor((safe % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE);
    const seconds = safe % SECONDS_PER_MINUTE;

    if (days > 0) return days + 'd ' + hours + 'h';
    if (hours > 0) return hours + 'h ' + minutes + 'm';
    if (minutes > 0) return minutes + 'm ' + seconds + 's';
    return seconds + 's';
  }

  /**
   * @param {number} durationMs
   * @returns {string}
   */
  function formatDurationMs(durationMs) {
    if (!Number.isFinite(durationMs) || durationMs <= 0) return '0 ms';
    if (durationMs < MILLIS_PER_SECOND) return Math.round(durationMs) + ' ms';
    return (durationMs / MILLIS_PER_SECOND).toFixed(1) + 's';
  }

  /**
   * @param {ServerRuntimeStats} runtime
   * @returns {string}
   */
  function formatRuntimeSummary(runtime) {
    return 'Uptime ' + formatUptime(runtime.uptimeSeconds) +
      META_SEPARATOR + 'Memory ' + formatBytes(runtime.heapUsedBytes) +
      ' / ' + formatBytes(runtime.heapMaxBytes);
  }

  /**
   * @param {number} count
   * @returns {string}
   */
  function formatActiveStreams(count) {
    return count === 0 ? 'Idle' : count + ' active';
  }

  /**
   * @param {SearchStats} search
   * @returns {string}
   */
  function formatCacheHitRate(search) {
    if (search.totalRequests <= 0) return 'No searches';
    const percent = Math.min(100, Math.max(0, Math.floor((search.cacheHits * 100) / search.totalRequests)));
    return percent + '% from cache';
  }

  /**
   * @param {number} peak
   * @returns {number}
   */
  function niceChartCeiling(peak) {
    if (!Number.isFinite(peak) || peak <= 0) return IDLE_SCALE_BYTES_PER_SECOND;
    const target = Math.max(peak, MIN_ACTIVE_SCALE_BYTES_PER_SECOND);
    let magnitude = 1;
    while (magnitude * 10 < target) {
      magnitude *= 10;
    }
    const normalized = target / magnitude;
    let factor = 10;
    if (normalized <= 1) factor = 1;
    else if (normalized <= 2) factor = 2;
    else if (normalized <= 5) factor = 5;
    return magnitude * factor;
  }

  /**
   * @param {number[]} values
   * @param {number} ceiling
   * @param {number} width
   * @param {number} height
   * @param {number} padTop
   * @param {number} padBottom
   * @returns {string}
   */
  function polylinePoints(values, ceiling, width, height, padTop, padBottom) {
    const bottomY = height - padBottom;
    const plotHeight = height - padTop - padBottom;
    const safeCeiling = Math.max(1, ceiling);

    /**
     * @param {number} value
     * @returns {string}
     */
    function yFor(value) {
      const safeValue = Math.max(0, value || 0);
      const ratio = Math.min(1, safeValue / safeCeiling);
      return (bottomY - ratio * plotHeight).toFixed(1);
    }

    if (!Array.isArray(values) || values.length === 0) {
      const y = bottomY.toFixed(1);
      return '0.0,' + y + ' ' + width.toFixed(1) + ',' + y;
    }
    if (values.length === 1) {
      const y = yFor(values[0]);
      return '0.0,' + y + ' ' + width.toFixed(1) + ',' + y;
    }

    const lastIndex = values.length - 1;
    const parts = [];
    for (let index = 0; index < values.length; index++) {
      const x = (index * width) / lastIndex;
      parts.push(x.toFixed(1) + ',' + yFor(values[index]));
    }
    return parts.join(' ');
  }

  /**
   * @param {string} polyline
   * @param {number} width
   * @param {number} height
   * @param {number} padBottom
   * @returns {string}
   */
  function areaPoints(polyline, width, height, padBottom) {
    const bottomY = (height - padBottom).toFixed(1);
    return '0.0,' + bottomY + ' ' + polyline + ' ' + width.toFixed(1) + ',' + bottomY;
  }

  /**
   * @param {string} tag
   * @param {string} [className]
   * @param {string} [text]
   * @returns {HTMLElement}
   */
  function createElement(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = text;
    return node;
  }

  /**
   * @param {string} tag
   * @param {Record<string, string>} attributes
   * @returns {SVGElement}
   */
  function createSvgElement(tag, attributes) {
    const node = document.createElementNS(SVG_NS, tag);
    for (const [key, value] of Object.entries(attributes)) {
      node.setAttribute(key, value);
    }
    return node;
  }

  /**
   * @param {HTMLElement[]} titleNodes
   * @param {string} metaText
   * @param {HTMLElement[]} rightNodes
   * @param {HTMLElement} [extraMainNode]
   * @returns {HTMLElement}
   */
  function createRow(titleNodes, metaText, rightNodes, extraMainNode) {
    const row = createElement('div', 'lock-row');
    const main = createElement('div', 'stats-row-main');
    const title = createElement('div', 'stats-row-title');
    for (const node of titleNodes) title.appendChild(node);
    main.appendChild(title);
    main.appendChild(createElement('div', 'stats-row-meta', metaText));
    if (extraMainNode) main.appendChild(extraMainNode);

    const right = createElement('div', 'stats-row-right');
    for (const node of rightNodes) right.appendChild(node);

    row.appendChild(main);
    row.appendChild(right);
    return row;
  }

  function updateBadge() {
    if (!badge || !badgeLabel) return;
    badge.classList.toggle('is-error', disconnected);
    badge.classList.toggle('is-paused', !disconnected && paused);
    if (disconnected) {
      badgeLabel.textContent = 'Disconnected';
    } else if (paused) {
      badgeLabel.textContent = 'Paused';
    } else {
      badgeLabel.textContent = liveLabel;
    }
  }

  /**
   * @param {ServerStatsSnapshot} snapshot
   * @param {UsenetPoolStats[]} pools
   */
  function renderSummary(snapshot, pools) {
    const openConnections = pools.reduce((sum, pool) => sum + pool.openConnections, 0);
    const activeConnections = pools.reduce((sum, pool) => sum + pool.activeConnections, 0);
    const maxConnections = pools.reduce((sum, pool) => sum + pool.maxConnections, 0);
    const totalBytes = pools.reduce((sum, pool) => sum + pool.bytesSinceStart, 0);
    const totalArticles = pools.reduce((sum, pool) => sum + pool.articlesSinceStart, 0);

    if (runtimeElement) runtimeElement.textContent = formatRuntimeSummary(snapshot.runtime);
    if (summaryStreamsValue) summaryStreamsValue.textContent = formatActiveStreams(snapshot.runtime.activeStreamCount);
    if (summaryStreamsSub) summaryStreamsSub.textContent = formatSpeed(snapshot.runtime.aggregateBytesPerSecond);
    if (summaryNntpValue) summaryNntpValue.textContent = openConnections + ' / ' + maxConnections + ' open';
    if (summaryNntpSub) summaryNntpSub.textContent = activeConnections + ' in use';
    if (summaryBytesValue) summaryBytesValue.textContent = formatBytes(totalBytes);
    if (summaryBytesSub) summaryBytesSub.textContent = formatCount(totalArticles, 'article');
    if (summarySearchValue) summarySearchValue.textContent = formatCacheHitRate(snapshot.search);
    if (summarySearchSub) {
      summarySearchSub.textContent = 'Average open time ' + formatDurationMs(snapshot.playback.averageOpenMs);
    }
  }

  /**
   * @param {ActivityHistory | undefined} activity
   */
  function renderActivity(activity) {
    if (!activity) return;
    const usenetSeries = Array.isArray(activity.usenetBytesPerSecond) ? activity.usenetBytesPerSecond : [];
    const streamSeries = Array.isArray(activity.streamBytesPerSecond) ? activity.streamBytesPerSecond : [];
    const ceiling = niceChartCeiling(Math.max(0, ...usenetSeries, ...streamSeries));

    const usenetLine = polylinePoints(
      usenetSeries,
      ceiling,
      MAIN_CHART_WIDTH,
      MAIN_CHART_HEIGHT,
      MAIN_CHART_PAD_TOP,
      MAIN_CHART_PAD_BOTTOM,
    );
    const usenetArea = areaPoints(
      usenetLine,
      MAIN_CHART_WIDTH,
      MAIN_CHART_HEIGHT,
      MAIN_CHART_PAD_BOTTOM,
    );
    const streamLine = polylinePoints(
      streamSeries,
      ceiling,
      MAIN_CHART_WIDTH,
      MAIN_CHART_HEIGHT,
      MAIN_CHART_PAD_TOP,
      MAIN_CHART_PAD_BOTTOM,
    );

    if (chartUsenetArea) chartUsenetArea.setAttribute('points', usenetArea);
    if (chartUsenetLine) chartUsenetLine.setAttribute('points', usenetLine);
    if (chartStreamLine) chartStreamLine.setAttribute('points', streamLine);

    const currentUsenet = usenetSeries.length > 0 ? usenetSeries[usenetSeries.length - 1] : 0;
    const currentStream = streamSeries.length > 0 ? streamSeries[streamSeries.length - 1] : 0;
    if (chartUsenetRate) chartUsenetRate.textContent = formatSpeed(currentUsenet);
    if (chartStreamRate) chartStreamRate.textContent = formatSpeed(currentStream);
    if (chartScale) chartScale.textContent = 'Scale ' + formatSpeed(ceiling);
  }

  /**
   * @param {number[]} series
   * @param {number} ceiling
   * @param {boolean} quotaReached
   * @returns {HTMLElement}
   */
  function createSparkline(series, ceiling, quotaReached) {
    const line = polylinePoints(
      series,
      ceiling,
      SPARKLINE_WIDTH,
      SPARKLINE_HEIGHT,
      SPARKLINE_PAD_TOP,
      SPARKLINE_PAD_BOTTOM,
    );
    const area = areaPoints(
      line,
      SPARKLINE_WIDTH,
      SPARKLINE_HEIGHT,
      SPARKLINE_PAD_BOTTOM,
    );
    const midY = (SPARKLINE_PAD_TOP + (SPARKLINE_HEIGHT - SPARKLINE_PAD_TOP - SPARKLINE_PAD_BOTTOM) * 0.5).toFixed(1);
    const errorSuffix = quotaReached ? ' is-error' : '';

    const wrap = createElement('div', 'stats-sparkline');
    const svg = createSvgElement('svg', {
      class: 'stats-sparkline-svg',
      viewBox: '0 0 ' + SPARKLINE_WIDTH + ' ' + SPARKLINE_HEIGHT,
      preserveAspectRatio: 'none',
      'aria-hidden': 'true',
    });
    svg.appendChild(createSvgElement('line', {
      class: 'stats-chart-grid',
      x1: '0',
      y1: midY,
      x2: String(SPARKLINE_WIDTH),
      y2: midY,
    }));
    svg.appendChild(createSvgElement('polygon', {
      class: 'stats-sparkline-area' + errorSuffix,
      points: area,
    }));
    svg.appendChild(createSvgElement('polyline', {
      class: 'stats-sparkline-line' + errorSuffix,
      points: line,
    }));
    wrap.appendChild(svg);
    wrap.appendChild(createElement('span', 'stats-sparkline-scale', formatSpeed(ceiling)));
    return wrap;
  }

  /**
   * @param {UsenetPoolStats[]} pools
   */
  function renderPools(pools) {
    if (!poolsElement) return;
    poolsElement.replaceChildren();
    if (!Array.isArray(pools) || pools.length === 0) {
      poolsElement.appendChild(createElement('p', 'stats-empty', 'No Usenet servers configured.'));
      return;
    }

    const fragment = document.createDocumentFragment();
    for (const pool of pools) {
      const history = Array.isArray(pool.bytesPerSecondHistory) ? pool.bytesPerSecondHistory : [];
      const ceiling = niceChartCeiling(Math.max(0, ...history));
      const quotaText = typeof pool.quotaGb === 'number' ? ' / ' + pool.quotaGb + ' GB' : '';
      const usageText = formatSpeed(pool.bytesPerSecond || 0) + META_SEPARATOR +
        formatBytes(pool.bytes) + quotaText + ' (' + formatCount(pool.articles, 'article') + ')';
      const pillClass = pool.quotaReached ? 'stats-pill is-error' : 'stats-pill is-ok';

      fragment.appendChild(createRow(
        [
          createElement('span', pillClass, pool.label),
          createElement('span', '', pool.host),
        ],
        usageText,
        [
          createElement('span', 'stats-pill', pool.openConnections + ' / ' + pool.maxConnections + ' open'),
          createElement('span', 'stats-row-meta', pool.activeConnections + ' in use'),
        ],
        createSparkline(history, ceiling, pool.quotaReached),
      ));
    }
    poolsElement.appendChild(fragment);
  }

  /**
   * @param {StreamStats[]} streams
   */
  function renderStreams(streams) {
    if (!streamsElement) return;
    streamsElement.replaceChildren();
    if (!Array.isArray(streams) || streams.length === 0) {
      streamsElement.appendChild(createElement('p', 'stats-empty', 'No streams played since server start.'));
      return;
    }

    const fragment = document.createDocumentFragment();
    for (const stream of streams) {
      const sizePart = stream.sizeBytes > 0
        ? formatBytes(stream.bytesServed) + ' / ' + formatBytes(stream.sizeBytes)
        : formatBytes(stream.bytesServed);
      const pillClass = stream.active ? 'stats-pill is-ok' : 'stats-pill';

      fragment.appendChild(createRow(
        [
          createElement('span', pillClass, stream.active ? 'Active' : 'Idle'),
          createElement('span', '', stream.releaseName),
        ],
        stream.targetLabel + META_SEPARATOR + sizePart,
        [createElement('span', 'stats-pill', formatSpeed(stream.bytesPerSecond))],
      ));
    }
    streamsElement.appendChild(fragment);
  }

  /**
   * @param {IndexerStats[]} indexers
   */
  function renderIndexers(indexers) {
    if (!indexersElement) return;
    indexersElement.replaceChildren();
    if (!Array.isArray(indexers) || indexers.length === 0) {
      indexersElement.appendChild(createElement('p', 'stats-empty', 'No indexers configured.'));
      return;
    }

    const fragment = document.createDocumentFragment();
    for (const indexer of indexers) {
      let pillClass = 'stats-pill';
      let statusLabel = 'Not checked';
      if (indexer.health === 'WORKING') {
        pillClass = 'stats-pill is-ok';
        statusLabel = 'Working';
      } else if (indexer.health === 'FAILED') {
        pillClass = 'stats-pill is-error';
        statusLabel = indexer.failureReason || 'Failed';
      }

      let meta = formatCount(indexer.queries, 'query', 'queries');
      if (indexer.failures > 0) meta += META_SEPARATOR + formatCount(indexer.failures, 'failure');
      if (indexer.queries > 0) meta += META_SEPARATOR + 'average ' + formatDurationMs(indexer.averageLatencyMs);

      fragment.appendChild(createRow(
        [
          createElement('span', 'priority-badge', '#' + indexer.slot),
          createElement('span', '', indexer.name),
        ],
        meta,
        [createElement('span', pillClass, statusLabel)],
      ));
    }
    indexersElement.appendChild(fragment);
  }

  /**
   * @param {PlaybackStats} playback
   * @param {LibraryStats} library
   */
  function renderLibrary(playback, library) {
    if (!libraryElement) return;
    libraryElement.replaceChildren();

    const chips = [
      ['Releases opened', playback.openedCount],
      ['Plays failed', playback.failedCount],
      ['Dead releases skipped', playback.deadReleasesSkipped],
      ['My List', library.myListCount],
      ['Continue watching', library.continueWatchingCount],
      ['Failed releases', library.failedReleases],
      ['Unavailable titles', library.unavailableTitles],
      ['Hidden titles', library.hiddenTitles],
      ['Release group locks', library.releaseGroupLocks],
      ['Series track preferences', library.trackSelections],
    ];

    const fragment = document.createDocumentFragment();
    for (const [label, value] of chips) {
      const chip = createElement('div', 'stats-chip');
      chip.appendChild(createElement('span', 'stats-chip-label', String(label)));
      chip.appendChild(createElement('span', 'stats-chip-value', String(value)));
      fragment.appendChild(chip);
    }
    libraryElement.appendChild(fragment);
  }

  /**
   * @param {ServerStatsSnapshot} snapshot
   */
  function applySnapshot(snapshot) {
    const pools = snapshot.usenetPools || [];
    renderSummary(snapshot, pools);
    renderActivity(snapshot.activity);
    renderPools(pools);
    renderStreams(snapshot.playback.recentStreams);
    renderIndexers(snapshot.search.indexers);
    renderLibrary(snapshot.playback, snapshot.library);
  }

  function poll() {
    if (polling || paused || document.hidden) return;
    polling = true;
    const generation = pollGeneration;

    fetch(statsUrl, {
      method: 'GET',
      cache: 'no-store',
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
      headers: { Accept: 'application/json' },
    })
      .then((response) => {
        if (!response.ok) throw new Error('HTTP ' + response.status);
        return response.json();
      })
      .then((/** @type {ServerStatsSnapshot} */ snapshot) => {
        if (generation !== pollGeneration || paused) return;
        disconnected = false;
        applySnapshot(snapshot);
        updateBadge();
      })
      .catch(() => {
        if (generation !== pollGeneration || paused) return;
        disconnected = true;
        updateBadge();
      })
      .finally(() => {
        polling = false;
      });
  }

  if (pauseButton) {
    pauseButton.addEventListener('click', () => {
      paused = !paused;
      if (paused) {
        pollGeneration++;
        disconnected = false;
      }
      pauseButton.textContent = paused ? 'Resume' : 'Pause';
      pauseButton.classList.toggle('is-active', paused);
      updateBadge();
      if (!paused) poll();
    });
  }

  document.addEventListener('visibilitychange', () => {
    if (!document.hidden && !paused) poll();
  });

  window.setInterval(poll, POLL_MS);
})();
