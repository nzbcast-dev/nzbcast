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

/**
 * The parts of a uPlot chart used here; the library is in vendor/uplot.
 * @typedef {object} UPlotChart
 * @property {number[][]} data
 * @property {{ idx?: number | null }} cursor
 * @property {(data: number[][]) => void} setData
 * @property {(size: { width: number, height: number }) => void} setSize
 */

/**
 * @typedef {object} UPlotLibrary
 * @property {(min: number, max: number, padding: number, extra: boolean) => number[]} rangeNum
 */

/**
 * @typedef {object} Sparkline
 * @property {HTMLElement} element
 * @property {(history: number[], quotaReached: boolean) => void} update
 */

(() => {
  const POLL_MS = 1000;
  const REQUEST_TIMEOUT_MS = 10000;
  const META_SEPARATOR = ' \u00B7 ';

  const SECONDS_PER_MINUTE = 60;
  const SECONDS_PER_HOUR = 3600;
  const SECONDS_PER_DAY = 86400;
  const MILLIS_PER_SECOND = 1000;

  // The wider step is for phones, where labels every 30 seconds do not fit.
  const TIME_LABEL_STEPS_SECONDS = [30, 60];
  const TIME_AXIS_HEIGHT = 24;
  const SPEED_AXIS_WIDTH = 72;
  // The last 30 seconds, at one sample a second.
  const SCALE_SAMPLES = 30;
  // Keeps a trickle of traffic from filling the whole chart.
  const MIN_CHART_BYTES_PER_SECOND = 10000;
  const CHART_HEADROOM = 0.1;
  // Appended to a six-digit hex color to set its opacity.
  const AREA_ALPHA_HEX = '2e'; // 18%
  const GRID_ALPHA_HEX = '73'; // 45%

  // Decimal units, matching formatBlockBytes in BlockUsage.kt.
  const KB = 1000;
  const MB = KB * 1000;
  const GB = MB * 1000;

  /** @type {UPlotLibrary & (new (options: object, data: number[][], container: HTMLElement) => UPlotChart)} */
  const uPlot = window['uPlot'];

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
  const chartElement = document.getElementById('stats-chart');
  const poolsElement = document.getElementById('stats-pools');
  const streamsElement = document.getElementById('stats-streams');
  const indexersElement = document.getElementById('stats-indexers');
  const libraryElement = document.getElementById('stats-library');

  // A canvas cannot use CSS variables, so read their values.
  const pageStyle = getComputedStyle(document.documentElement);
  const colors = {
    accent: pageStyle.getPropertyValue('--accent').trim(),
    accentWarm: pageStyle.getPropertyValue('--accent-warm').trim(),
    error: pageStyle.getPropertyValue('--error').trim(),
    line: pageStyle.getPropertyValue('--line').trim(),
    placeholder: pageStyle.getPropertyValue('--placeholder').trim(),
  };

  const activityChart = chartElement ? createActivityChart(chartElement) : null;
  /** @type {Sparkline[]} One per Usenet server, reused by every poll. */
  const sparklines = [];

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

  /**
   * The highest speed any line reached lately, or 0 without traffic.
   * @param {UPlotChart} chart
   * @returns {number}
   */
  function recentPeak(chart) {
    return Math.max(0, ...chart.data.slice(1).flatMap((series) => series.slice(-SCALE_SAMPLES)));
  }

  /**
   * Fits the speed axis to recent traffic, so an old burst runs off the top instead of flattening what followed it.
   * @param {UPlotChart} chart
   * @returns {number[]}
   */
  function speedRange(chart) {
    const peak = Math.max(MIN_CHART_BYTES_PER_SECOND, recentPeak(chart));
    return uPlot.rangeNum(0, peak, CHART_HEADROOM, true);
  }

  /**
   * Draws an empty chart that fills the container and follows its size.
   * @param {HTMLElement} container
   * @param {object} options
   * @returns {UPlotChart}
   */
  function createChart(container, options) {
    const containerSize = () => ({
      width: container.clientWidth,
      height: container.clientHeight,
    });
    const chart = new uPlot(
      {
        ...containerSize(),
        legend: { show: false },
        scales: {
          x: { time: false },
          y: { range: speedRange },
        },
        ...options,
      },
      [[]],
      container,
    );
    new ResizeObserver(() => chart.setSize(containerSize())).observe(container);
    return chart;
  }

  /**
   * @param {HTMLElement} container
   * @returns {UPlotChart}
   */
  function createActivityChart(container) {
    const axis = {
      stroke: colors.placeholder,
      font: '11px system-ui',
      grid: { stroke: colors.line + GRID_ALPHA_HEX, width: 1, dash: [3, 4] },
      ticks: { show: false },
    };
    return createChart(container, {
      // Top, right, bottom, left, in CSS pixels.
      padding: [8, 16, 0, 0],
      cursor: {
        // A tap never leaves the chart, which would hold the speeds at the tapped moment.
        show: window.matchMedia('(hover: hover)').matches,
        y: false,
        drag: { x: false, y: false },
      },
      series: [
        {},
        { stroke: colors.accent, width: 2, fill: colors.accent + AREA_ALPHA_HEX, points: { show: false } },
        { stroke: colors.accentWarm, width: 2, points: { show: false } },
      ],
      axes: [
        {
          ...axis,
          size: TIME_AXIS_HEIGHT,
          incrs: TIME_LABEL_STEPS_SECONDS,
          values: (_, seconds) => seconds.map((second) => (second === 0 ? 'Now' : second + 's')),
        },
        {
          ...axis,
          size: SPEED_AXIS_WIDTH,
          values: (_, speeds) => speeds.map(formatSpeed),
        },
      ],
      hooks: { setCursor: [showActivityRates] },
    });
  }

  /**
   * Shows the speeds under the pointer, or the latest ones when it is elsewhere.
   * @param {UPlotChart} chart
   */
  function showActivityRates(chart) {
    const [, usenetSeries, streamSeries] = chart.data;
    // uPlot also calls this on creation, before any data has arrived.
    if (!usenetSeries || !streamSeries) return;

    const index = chart.cursor.idx ?? usenetSeries.length - 1;
    if (chartUsenetRate) chartUsenetRate.textContent = formatSpeed(usenetSeries[index] || 0);
    if (chartStreamRate) chartStreamRate.textContent = formatSpeed(streamSeries[index] || 0);
  }

  /**
   * @returns {Sparkline}
   */
  function createSparkline() {
    const element = createElement('div', 'stats-sparkline');
    const peakLabel = createElement('span', 'stats-sparkline-peak');
    let color = colors.accent;

    const chart = createChart(element, {
      padding: [4, 0, 3, 0],
      cursor: { show: false },
      series: [
        {},
        { stroke: () => color, width: 1.5, fill: () => color + AREA_ALPHA_HEX, points: { show: false } },
      ],
      axes: [{ show: false }, { show: false }],
      hooks: {
        draw: [
          (self) => {
            const peak = recentPeak(self);
            peakLabel.textContent = peak > 0 ? '30s peak ' + formatSpeed(peak) : '';
          },
        ],
      },
    });
    element.appendChild(peakLabel);

    return {
      element,
      update(history, quotaReached) {
        color = quotaReached ? colors.error : colors.accent;
        chart.setData([history.map((_, index) => index), history]);
      },
    };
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
    if (!activity || !activityChart) return;

    const usenetSeries = activity.usenetBytesPerSecond;
    const secondsFromNow = usenetSeries.map((_, index) => (index - usenetSeries.length + 1) * activity.intervalSeconds);

    activityChart.setData([secondsFromNow, usenetSeries, activity.streamBytesPerSecond]);
    showActivityRates(activityChart);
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
    for (const [index, pool] of pools.entries()) {
      sparklines[index] ??= createSparkline();
      sparklines[index].update(pool.bytesPerSecondHistory, pool.quotaReached);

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
        sparklines[index].element,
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

  poll();
  window.setInterval(poll, POLL_MS);
})();
