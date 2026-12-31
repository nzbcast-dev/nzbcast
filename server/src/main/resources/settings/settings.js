/**
 * @typedef {object} SettingsPrefixes
 * @property {string} indexer
 * @property {string} block
 * @property {string} clear
 */

/**
 * @typedef {object} SettingsSuffixes
 * @property {string} sourceSlot
 * @property {string} name
 * @property {string} url
 * @property {string} apiKey
 * @property {string} timeout
 * @property {string} queryUserAgent
 * @property {string} enabled
 * @property {string} host
 * @property {string} port
 * @property {string} tls
 * @property {string} user
 * @property {string} pass
 * @property {string} clearPass
 */

/**
 * @typedef {object} SettingsLimits
 * @property {number} minPort
 * @property {number} maxPort
 * @property {number} minIndexerTimeoutSeconds
 * @property {number} maxIndexerTimeoutSeconds
 */

/**
 * @typedef {object} SettingsEndpoints
 * @property {string} testTmdb
 * @property {string} testOmdb
 * @property {string} testIndexer
 * @property {string} testUsenet
 * @property {string} health
 * @property {string} resetFailed
 * @property {string} clearReleaseGroups
 * @property {string} clearTrackSelections
 */

/**
 * @typedef {object} SettingsTestKinds
 * @property {string} tmdb
 * @property {string} omdb
 * @property {string} primaryUsenet
 * @property {string} blockUsenet
 */

/**
 * @typedef {object} SettingsFields
 * @property {string} tmdbReadToken
 * @property {string} omdbApiKey
 * @property {string} omdbApiKeyClear
 * @property {string} usenetHost
 * @property {string} usenetPort
 * @property {string} usenetTls
 * @property {string} usenetUser
 * @property {string} usenetPass
 * @property {string} usenetPassClear
 * @property {string} nzbcastPassword
 * @property {string} nzbcastPasswordConfirm
 * @property {string} indexerQueryUserAgent
 * @property {string} metadataUserAgent
 */

/**
 * Mirrors SettingsClientConfig.kt; keep the two in sync.
 * @typedef {object} SettingsClientConfig
 * @property {string} indexersErrorField
 * @property {string} plainNntpPort
 * @property {string} flagTrue
 * @property {string} hiddenPartSuffix
 * @property {string} secretSetPlaceholder
 * @property {string} secretUnsetPlaceholder
 * @property {string} bootIdHeader
 * @property {string} savedQueryParam
 * @property {SettingsPrefixes} prefixes
 * @property {SettingsSuffixes} suffixes
 * @property {string[]} indexerParts
 * @property {string[]} blockParts
 * @property {SettingsLimits} limits
 * @property {SettingsEndpoints} endpoints
 * @property {SettingsTestKinds} testKinds
 * @property {SettingsFields} fields
 */

/**
 * Mirrors TestResult.kt.
 * @typedef {object} TestResult
 * @property {boolean} [ok]
 * @property {string} [message]
 * @property {number | null} [latencyMs]
 */

/**
 * Mirrors ResetFailedResult.kt.
 * @typedef {object} ResetFailedResult
 * @property {number} failedCount
 * @property {number} unavailableCount
 * @property {number} hiddenPlayabilityCount
 */

/**
 * Mirrors ResetBlockUsageResult.kt.
 * @typedef {object} ResetBlockUsageResult
 * @property {string} usageText
 * @property {string} telemetrySub
 * @property {boolean} anyQuotaReached
 */

(function () {
  const configElement = document.getElementById('settings-config');
  const form = document.getElementById('settings-form');
  if (!configElement || !form) return;

  /** @type {SettingsClientConfig} */
  const config = JSON.parse(configElement.textContent || '{}');
  const prefixes = config.prefixes;
  const suffixes = config.suffixes;
  const limits = config.limits;
  const endpoints = config.endpoints;
  const fields = config.fields;
  const BOOL_TRUE = 'true';
  const BOOL_FALSE = 'false';

  /**
   * @param {Element | null} input
   * @returns {string | null}
   */
  function trimmedValueOrNull(input) {
    if (!(input instanceof HTMLInputElement)) return null;
    return input.value.trim();
  }

  const railLinks = Array.prototype.slice.call(document.querySelectorAll('[data-rail-link]'));
  const sectionCards = Array.prototype.slice.call(document.querySelectorAll('section.settings-card[id]'));
  let activeSectionId = null;

  function setActiveRail(sectionId) {
    if (sectionId === activeSectionId) return;
    activeSectionId = sectionId;
    railLinks.forEach(function (link) {
      const active = link.dataset.railLink === sectionId;
      link.classList.toggle('active', active);
      if (active) {
        link.setAttribute('aria-current', 'true');
        const rail = link.parentElement;
        if (rail && rail.scrollWidth > rail.clientWidth) {
          rail.scrollLeft = link.offsetLeft - (rail.clientWidth - link.offsetWidth) / 2;
        }
      } else {
        link.removeAttribute('aria-current');
      }
    });
  }

  railLinks.forEach(function (link) {
    link.addEventListener('click', function () {
      setActiveRail(link.dataset.railLink);
    });
  });

  if (typeof IntersectionObserver !== 'undefined' && sectionCards.length > 0) {
    const visibleSections = {};

    function updateRailFromVisible() {
      const atBottom = window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 2;
      if (atBottom) {
        const lastSection = sectionCards[sectionCards.length - 1];
        if (lastSection && lastSection.id) setActiveRail(lastSection.id);
        return;
      }
      for (let i = 0; i < sectionCards.length; i++) {
        const sectionId = sectionCards[i].id;
        if (sectionId && visibleSections[sectionId]) {
          setActiveRail(sectionId);
          return;
        }
      }
    }

    const railObserver = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        if (!entry.target.id) return;
        if (entry.isIntersecting) {
          visibleSections[entry.target.id] = true;
        } else {
          delete visibleSections[entry.target.id];
        }
      });
      updateRailFromVisible();
    }, { rootMargin: '-20% 0px -65% 0px' });

    sectionCards.forEach(function (section) {
      railObserver.observe(section);
    });

    window.addEventListener('scroll', updateRailFromVisible, { passive: true });
  }

  function revealAndScrollToError(errorElement) {
    if (!errorElement) return;
    const container = errorElement.closest('.field-group') || errorElement;
    const detailsParent = container.closest('details');
    if (detailsParent) detailsParent.open = true;
    const section = container.closest('section.settings-card[id]');
    if (section && section.id) setActiveRail(section.id);
    if (typeof container.scrollIntoView === 'function') {
      container.scrollIntoView({ block: 'center' });
    }
    const focusTarget = container.querySelector('input:not([type="hidden"]), select');
    if (focusTarget && typeof focusTarget.focus === 'function') {
      focusTarget.focus({ preventScroll: true });
    }
  }

  if (document.getElementById('server-error-banner')) {
    const firstError = Array.prototype.slice.call(form.querySelectorAll('[data-error-for]')).find(function (el) {
      return !el.hidden && el.textContent.trim().length > 0;
    });
    revealAndScrollToError(firstError);
  }

  const indexerList = document.getElementById('indexer-list');
  const indexerTemplate = document.getElementById('indexer-template');
  const addIndexerButton = document.getElementById('add-indexer');
  const blockList = document.getElementById('block-list');
  const blockTemplate = document.getElementById('block-template');
  const addBlockButton = document.getElementById('add-block');
  const blocksEmpty = document.getElementById('blocks-empty');

  function indexerPrefix(slot) {
    return slot === 1 ? prefixes.indexer : prefixes.indexer + slot + '_';
  }

  function blockPrefix(slot) {
    return prefixes.block + slot + '_';
  }

  function setFieldAriaError(group, errorId, isInvalid) {
    if (!group) return;
    const controls = group.matches('fieldset')
      ? [group]
      : group.querySelectorAll('input:not([type="hidden"]), select');
    controls.forEach(function (control) {
      if (isInvalid) {
        control.setAttribute('aria-invalid', 'true');
        if (errorId) control.setAttribute('aria-describedby', errorId);
      } else {
        control.removeAttribute('aria-invalid');
        if (errorId && control.getAttribute('aria-describedby') === errorId) {
          control.removeAttribute('aria-describedby');
        }
      }
    });
  }

  function clearFieldError(fieldName) {
    const errorElement = form.querySelector('[data-error-for="' + fieldName + '"]');
    if (!errorElement) return;
    errorElement.textContent = '';
    errorElement.hidden = true;
    const group = errorElement.closest('.field-group') || errorElement.closest('label');
    if (group) {
      group.classList.remove('field-invalid');
      setFieldAriaError(group, errorElement.id, false);
    }
  }

  function setFieldError(fieldName, message) {
    const errorElement = form.querySelector('[data-error-for="' + fieldName + '"]');
    if (!errorElement) return;
    if (!errorElement.id) errorElement.id = 'error-' + fieldName;
    errorElement.textContent = message;
    errorElement.hidden = false;
    const group = errorElement.closest('.field-group') || errorElement.closest('label');
    if (group) {
      group.classList.add('field-invalid');
      setFieldAriaError(group, errorElement.id, true);
    }
  }

  function refreshSectionBadges() {
    sectionCards.forEach(function (section) {
      const badge = document.querySelector('[data-rail-error="' + section.id + '"]');
      if (!badge) return;
      let count = 0;
      section.querySelectorAll('[data-error-for]').forEach(function (element) {
        if (!element.hidden && element.textContent.trim().length > 0) count++;
      });
      badge.hidden = count === 0;
      badge.textContent = String(count);
    });
  }

  function updateIndexerCardTitle(card, slot) {
    const titleElement = card.querySelector('[data-card-title]');
    if (!titleElement) return;
    const nameInput = card.querySelector('[data-part="' + suffixes.name + '"]');
    const urlInput = card.querySelector('[data-part="' + suffixes.url + '"]');
    const name = nameInput ? nameInput.value.trim() : '';
    const url = urlInput ? urlInput.value.trim() : '';
    titleElement.textContent = name || url || ('Indexer #' + slot);
  }

  function updateBlockCardTitle(card, slot) {
    const titleElement = card.querySelector('[data-card-title]');
    if (!titleElement) return;
    const hostInput = card.querySelector('[data-part="' + suffixes.host + '"]');
    const host = hostInput ? hostInput.value.trim() : '';
    titleElement.textContent = host || ('Block Server #' + slot);
  }

  function updateCardListButtonStates(list, cardSelector, removeSelector, emptyElement) {
    if (!list) return [];
    const cards = Array.prototype.slice.call(list.querySelectorAll(cardSelector));
    if (emptyElement) emptyElement.hidden = cards.length > 0;
    cards.forEach(function (card, index) {
      const moveUpButton = card.querySelector('[data-move-up]');
      const moveDownButton = card.querySelector('[data-move-down]');
      if (moveUpButton) moveUpButton.disabled = index === 0;
      if (moveDownButton) moveDownButton.disabled = index === cards.length - 1;
      if (removeSelector) {
        const removeButton = card.querySelector(removeSelector);
        if (removeButton) removeButton.disabled = cards.length <= 1;
      }
    });
    return cards;
  }

  function renumberCardList(options) {
    const cards = updateCardListButtonStates(
      options.list,
      options.cardSelector,
      options.removeSelector,
      options.emptyElement
    );
    cards.forEach(function (card, index) {
      const slot = index + 1;
      const prefix = options.prefixForSlot(slot);
      const badge = card.querySelector('[data-priority]');
      if (badge) badge.textContent = '#' + slot;
      options.updateTitle(card, slot);

      options.parts.forEach(function (part) {
        const element = card.querySelector('[data-part="' + part + '"]');
        if (element) {
          element.name = prefix + part;
          if (part !== suffixes.sourceSlot) element.id = prefix + part;
        }
        const hiddenSel = '[data-part="' + part + config.hiddenPartSuffix + '"]';
        const hiddenInput = card.querySelector(hiddenSel);
        if (hiddenInput) hiddenInput.name = prefix + part;
        const labelElement = card.querySelector('[data-for-part="' + part + '"]');
        if (labelElement) labelElement.htmlFor = prefix + part;
        const errorElement = card.querySelector('[data-error-part="' + part + '"]');
        if (errorElement) {
          errorElement.dataset.errorFor = prefix + part;
          errorElement.id = 'error-' + prefix + part;
          if (element && !errorElement.hidden && errorElement.textContent.trim().length > 0) {
            element.setAttribute('aria-describedby', errorElement.id);
          }
        }
      });

      if (options.clearPart) {
        const clearInput = card.querySelector('[data-part="' + options.clearPart + '"]');
        if (clearInput) {
          clearInput.name = prefixes.clear + prefix + options.clearSuffix;
          clearInput.id = prefixes.clear + prefix + options.clearSuffix;
        }
        const clearButton = card.querySelector('[data-clear-secret]');
        if (clearButton) {
          clearButton.dataset.clearSecret = prefix + options.clearSuffix;
        }
      }
    });
  }

  function isSecretCleared(clearInput) {
    return Boolean(clearInput && clearInput.value === BOOL_TRUE);
  }

  function setSecretCleared(clearInput, cleared) {
    if (clearInput) clearInput.value = cleared ? BOOL_TRUE : BOOL_FALSE;
  }

  function secretControls(wrap) {
    if (!wrap) return null;
    return {
      clearInput: wrap.querySelector('input[data-clear-input]'),
      clearButton: wrap.querySelector('[data-clear-secret]'),
      secretInput: wrap.querySelector('input[type="password"]')
    };
  }

  function syncSecretWrapState(wrap) {
    const controls = secretControls(wrap);
    if (!controls || !controls.clearInput || !controls.clearButton || !controls.secretInput) return;

    const cleared = isSecretCleared(controls.clearInput);
    controls.clearButton.hidden = cleared;
    wrap.classList.toggle('has-clear', !cleared);
    if (cleared) {
      controls.secretInput.placeholder = config.secretUnsetPlaceholder;
    } else if (controls.secretInput.placeholder === config.secretUnsetPlaceholder) {
      controls.secretInput.placeholder = config.secretSetPlaceholder;
    }
  }

  function syncAllSecretWraps() {
    form.querySelectorAll('.secret-input-wrap').forEach(syncSecretWrapState);
  }

  function onClearSecretClicked(clearButton) {
    const wrap = clearButton.closest('.secret-input-wrap');
    const controls = secretControls(wrap);
    if (!controls) return;

    if (controls.secretInput && controls.secretInput.value.length > 0) {
      controls.secretInput.value = '';
      controls.secretInput.focus();
      return;
    }

    setSecretCleared(controls.clearInput, true);
    if (controls.secretInput) controls.secretInput.focus();
    syncSecretWrapState(wrap);
  }

  function renumberIndexers() {
    renumberCardList({
      list: indexerList,
      cardSelector: '[data-indexer-card]',
      removeSelector: '[data-remove-indexer]',
      emptyElement: null,
      prefixForSlot: indexerPrefix,
      updateTitle: updateIndexerCardTitle,
      parts: config.indexerParts,
      clearPart: null,
      clearSuffix: null
    });
  }

  function renumberBlocks() {
    renumberCardList({
      list: blockList,
      cardSelector: '[data-block-card]',
      removeSelector: null,
      emptyElement: blocksEmpty,
      prefixForSlot: blockPrefix,
      updateTitle: updateBlockCardTitle,
      parts: config.blockParts,
      clearPart: suffixes.clearPass,
      clearSuffix: suffixes.pass
    });
  }

  updateCardListButtonStates(indexerList, '[data-indexer-card]', '[data-remove-indexer]', null);
  updateCardListButtonStates(blockList, '[data-block-card]', null, blocksEmpty);

  if (addIndexerButton && indexerTemplate && indexerList) {
    addIndexerButton.addEventListener('click', function () {
      const clone = indexerTemplate.content.firstElementChild.cloneNode(true);
      indexerList.appendChild(clone);
      renumberIndexers();
      clearFieldError(config.indexersErrorField);
      refreshSectionBadges();
      const urlInput = clone.querySelector('[data-part="' + suffixes.url + '"]');
      if (urlInput) urlInput.focus();
    });
  }

  if (addBlockButton && blockTemplate && blockList) {
    addBlockButton.addEventListener('click', function () {
      const clone = blockTemplate.content.firstElementChild.cloneNode(true);
      blockList.appendChild(clone);
      renumberBlocks();
      const hostInput = clone.querySelector('[data-part="' + suffixes.host + '"]');
      if (hostInput) hostInput.focus();
    });
  }

  function failOptionalInteger(fieldId, message, resultElement) {
    if (fieldId) setFieldError(fieldId, message);
    refreshSectionBadges();
    if (resultElement) {
      resultElement.hidden = false;
      resultElement.className = 'test-result fail';
      resultElement.textContent = message;
    }
    return false;
  }

  function parseOptionalInteger(raw, minimum, maximum, fieldId, message, resultElement) {
    if (!raw) {
      if (fieldId) clearFieldError(fieldId);
      refreshSectionBadges();
      return null;
    }
    if (!/^\d+$/.test(raw)) {
      return failOptionalInteger(fieldId, message, resultElement);
    }
    const number = Number(raw);
    if (!isFinite(number) || number < minimum || number > maximum) {
      return failOptionalInteger(fieldId, message, resultElement);
    }
    if (fieldId) clearFieldError(fieldId);
    refreshSectionBadges();
    return number;
  }

  function moveCard(card, beforeNode, renumber) {
    if (!card || !beforeNode) return false;
    card.parentElement.insertBefore(card, beforeNode);
    renumber();
    return true;
  }

  form.addEventListener('click', function (event) {
    const target = event.target;
    const clearSecretButton = target.closest('[data-clear-secret]');
    if (clearSecretButton) {
      onClearSecretClicked(clearSecretButton);
      return;
    }

    const moveUpButton = target.closest('[data-move-up]');
    if (moveUpButton) {
      const indexerUpCard = moveUpButton.closest('[data-indexer-card]');
      if (indexerUpCard) moveCard(indexerUpCard, indexerUpCard.previousElementSibling, renumberIndexers);
      const blockUpCard = moveUpButton.closest('[data-block-card]');
      if (blockUpCard) moveCard(blockUpCard, blockUpCard.previousElementSibling, renumberBlocks);
      return;
    }

    const moveDownButton = target.closest('[data-move-down]');
    if (moveDownButton) {
      const indexerDownCard = moveDownButton.closest('[data-indexer-card]');
      if (indexerDownCard && indexerDownCard.nextElementSibling) {
        moveCard(indexerDownCard.nextElementSibling, indexerDownCard, renumberIndexers);
      }
      const blockDownCard = moveDownButton.closest('[data-block-card]');
      if (blockDownCard && blockDownCard.nextElementSibling) {
        moveCard(blockDownCard.nextElementSibling, blockDownCard, renumberBlocks);
      }
      return;
    }

    const removeIndexerButton = target.closest('[data-remove-indexer]');
    if (removeIndexerButton) {
      const remainingCards = indexerList.querySelectorAll('[data-indexer-card]');
      if (remainingCards.length <= 1) {
        setFieldError(config.indexersErrorField, 'At least one indexer is required.');
        refreshSectionBadges();
        return;
      }
      removeIndexerButton.closest('[data-indexer-card]').remove();
      renumberIndexers();
      clearFieldError(config.indexersErrorField);
      refreshSectionBadges();
      return;
    }

    const removeBlockButton = target.closest('[data-remove-block]');
    if (removeBlockButton) {
      removeBlockButton.closest('[data-block-card]').remove();
      renumberBlocks();
      refreshSectionBadges();
      return;
    }

    const testTmdbButton = target.closest('[data-test="' + config.testKinds.tmdb + '"]');
    if (testTmdbButton) {
      const tokenInput = document.getElementById(fields.tmdbReadToken);
      const typedToken = tokenInput ? tokenInput.value.trim() : '';
      const hasSavedToken = tokenInput && tokenInput.dataset.hasSaved === config.flagTrue;
      const metadataUserAgent = trimmedValueOrNull(document.getElementById(fields.metadataUserAgent));

      runTest(
        testTmdbButton,
        document.getElementById('test-result-tmdb'),
        endpoints.testTmdb,
        {
          token: typedToken ? tokenInput.value : null,
          useSaved: !typedToken && hasSavedToken,
          userAgent: metadataUserAgent
        }
      );
      return;
    }

    const testOmdbButton = target.closest('[data-test="' + config.testKinds.omdb + '"]');
    if (testOmdbButton) {
      const omdbInput = document.getElementById(fields.omdbApiKey);
      const clearOmdbInput = document.getElementById(fields.omdbApiKeyClear);
      const omdbCleared = isSecretCleared(clearOmdbInput);
      const omdbTyped = omdbInput ? omdbInput.value.trim() : '';
      const omdbHasSaved = omdbInput && omdbInput.dataset.hasSaved === config.flagTrue;
      const metadataUserAgent = trimmedValueOrNull(document.getElementById(fields.metadataUserAgent));

      runTest(
        testOmdbButton,
        document.getElementById('test-result-omdb'),
        endpoints.testOmdb,
        {
          apiKey: omdbCleared ? null : (omdbTyped ? omdbInput.value : null),
          useSaved: !omdbCleared && !omdbTyped && omdbHasSaved,
          userAgent: metadataUserAgent
        }
      );
      return;
    }

    const testIndexerButton = target.closest('[data-test-indexer]');
    if (testIndexerButton) {
      renumberIndexers();
      const testIndexerCard = testIndexerButton.closest('[data-indexer-card]');
      const indexerResultElement = testIndexerCard.querySelector('[data-test-result]');
      const indexerUrl = testIndexerCard.querySelector('[data-part="' + suffixes.url + '"]').value.trim();
      const indexerKeyInput = testIndexerCard.querySelector('[data-part="' + suffixes.apiKey + '"]');
      const indexerTypedKey = indexerKeyInput ? indexerKeyInput.value : '';
      const indexerHasSaved = testIndexerCard.dataset.savedHasKey === config.flagTrue;
      const indexerSourceRaw = testIndexerCard.querySelector('[data-part="' + suffixes.sourceSlot + '"]').value.trim();
      const indexerSavedSlot = (indexerHasSaved && /^\d+$/.test(indexerSourceRaw))
        ? Number(indexerSourceRaw)
        : null;
      const indexerTimeoutInput = testIndexerCard.querySelector('[data-part="' + suffixes.timeout + '"]');
      const indexerTimeoutRaw = indexerTimeoutInput ? indexerTimeoutInput.value.trim() : '';
      const indexerTimeout = parseOptionalInteger(
        indexerTimeoutRaw,
        limits.minIndexerTimeoutSeconds,
        limits.maxIndexerTimeoutSeconds,
        indexerTimeoutInput ? indexerTimeoutInput.id : '',
        'Timeout must be between ' + limits.minIndexerTimeoutSeconds + ' and ' +
          limits.maxIndexerTimeoutSeconds + ' seconds.',
        indexerResultElement
      );
      if (indexerTimeout === false) return;

      const cardQueryUserAgent = trimmedValueOrNull(
        testIndexerCard.querySelector('[data-part="' + suffixes.queryUserAgent + '"]')
      );
      const globalQueryUserAgent = trimmedValueOrNull(document.getElementById(fields.indexerQueryUserAgent));
      const effectiveQueryUserAgent = cardQueryUserAgent || globalQueryUserAgent;

      runTest(
        testIndexerButton,
        indexerResultElement,
        endpoints.testIndexer,
        {
          url: indexerUrl,
          apiKey: indexerTypedKey.trim() ? indexerTypedKey : null,
          savedSlot: indexerSavedSlot,
          timeoutSeconds: indexerTimeout,
          queryUserAgent: effectiveQueryUserAgent
        }
      );
      return;
    }

    const testUsenetPrimaryButton = target.closest('[data-test-usenet="' + config.testKinds.primaryUsenet + '"]');
    if (testUsenetPrimaryButton) {
      const primaryResultElement = document.getElementById('test-result-usenet-primary');
      const primaryHost = document.getElementById(fields.usenetHost).value.trim();
      const primaryPortRaw = document.getElementById(fields.usenetPort).value.trim();
      const primaryPort = parseOptionalInteger(
        primaryPortRaw,
        limits.minPort,
        limits.maxPort,
        fields.usenetPort,
        'Port must be a whole number from ' + limits.minPort + ' to ' + limits.maxPort + '.',
        primaryResultElement
      );
      if (primaryPort === false) return;
      const primaryTls = document.getElementById(fields.usenetTls).checked;
      const primaryUsername = document.getElementById(fields.usenetUser).value;
      const primaryPasswordInput = document.getElementById(fields.usenetPass);
      const primaryPassword = primaryPasswordInput ? primaryPasswordInput.value : '';
      const primaryClearInput = document.getElementById(fields.usenetPassClear);
      const primaryCleared = isSecretCleared(primaryClearInput);
      const primaryHasSaved = primaryPasswordInput && primaryPasswordInput.dataset.hasSaved === config.flagTrue;
      const useSavedPrimary = !primaryCleared && !primaryPassword.trim() && primaryHasSaved;
      runTest(
        testUsenetPrimaryButton,
        primaryResultElement,
        endpoints.testUsenet,
        {
          host: primaryHost,
          port: primaryPort,
          tls: primaryTls,
          username: primaryUsername.trim() ? primaryUsername : null,
          password: primaryCleared ? null : (primaryPassword.trim() ? primaryPassword : null),
          savedKind: useSavedPrimary ? config.testKinds.primaryUsenet : null,
          savedSlot: null
        }
      );
      return;
    }

    const testUsenetBlockButton = target.closest('[data-test-block]');
    if (testUsenetBlockButton) {
      renumberBlocks();
      const testBlockCard = testUsenetBlockButton.closest('[data-block-card]');
      const blockResultElement = testBlockCard.querySelector('[data-test-result]');
      const blockHost = testBlockCard.querySelector('[data-part="' + suffixes.host + '"]').value.trim();
      const blockPortInput = testBlockCard.querySelector('[data-part="' + suffixes.port + '"]');
      const blockPortRaw = blockPortInput ? blockPortInput.value.trim() : '';
      const blockPort = parseOptionalInteger(
        blockPortRaw,
        limits.minPort,
        limits.maxPort,
        blockPortInput ? blockPortInput.id : '',
        'Port must be a whole number from ' + limits.minPort + ' to ' + limits.maxPort + '.',
        blockResultElement
      );
      if (blockPort === false) return;
      const blockTls = testBlockCard.querySelector('[data-part="' + suffixes.tls + '"]').checked;
      const blockUsername = testBlockCard.querySelector('[data-part="' + suffixes.user + '"]').value;
      const blockPasswordInput = testBlockCard.querySelector('[data-part="' + suffixes.pass + '"]');
      const blockPassword = blockPasswordInput ? blockPasswordInput.value : '';
      const blockClearInput = testBlockCard.querySelector('[data-part="' + suffixes.clearPass + '"]');
      const blockCleared = isSecretCleared(blockClearInput);
      const blockHasSaved = testBlockCard.dataset.savedHasPass === config.flagTrue;
      const blockSourceRaw = testBlockCard.querySelector('[data-part="' + suffixes.sourceSlot + '"]').value.trim();
      const blockSavedSlot = (!blockCleared && !blockPassword.trim() && blockHasSaved && /^\d+$/.test(blockSourceRaw))
        ? Number(blockSourceRaw)
        : null;
      runTest(
        testUsenetBlockButton,
        blockResultElement,
        endpoints.testUsenet,
        {
          host: blockHost,
          port: blockPort,
          tls: blockTls,
          username: blockUsername.trim() ? blockUsername : null,
          password: blockCleared ? null : (blockPassword.trim() ? blockPassword : null),
          savedKind: blockSavedSlot !== null ? config.testKinds.blockUsenet : null,
          savedSlot: blockSavedSlot
        }
      );
    }
  });

  function runTest(button, resultElement, endpoint, payload) {
    if (!resultElement) return;
    button.disabled = true;
    resultElement.hidden = false;
    resultElement.className = 'test-result loading';
    resultElement.textContent = 'Testing...';
    fetch(endpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    })
      .then(function (response) {
        return response.json().then(function (data) {
          return { status: response.status, data: data };
        });
      })
      .then(function (responsePayload) {
        /** @type {TestResult} */
        const data = responsePayload.data || {};
        const suffix = typeof data.latencyMs === 'number' ? ' (' + data.latencyMs + ' ms)' : '';
        resultElement.className = data.ok ? 'test-result ok' : 'test-result fail';
        resultElement.textContent = (data.message || 'Done.') + suffix;
      })
      .catch(function () {
        resultElement.className = 'test-result fail';
        resultElement.textContent = 'Request failed. Check server connection.';
      })
      .then(function () {
        button.disabled = false;
      });
  }

  form.addEventListener('change', function (event) {
    const target = event.target;
    if (target.id === fields.usenetTls || target.dataset.part === suffixes.tls) {
      target.dataset.tlsManual = config.flagTrue;
      return;
    }
    if (target.dataset.part === suffixes.enabled && indexerList && target.closest('[data-indexer-card]')) {
      const enabledSel = '[data-indexer-card] [data-part="' + suffixes.enabled + '"]';
      const anyEnabled = Array.prototype.slice.call(
        indexerList.querySelectorAll(enabledSel)
      ).some(function (checkbox) { return checkbox.checked; });
      if (anyEnabled) {
        clearFieldError(config.indexersErrorField);
        refreshSectionBadges();
      }
      return;
    }
    if (target.type === 'checkbox' && target.name && target.closest('.checkbox-group')) {
      clearFieldError(target.name);
      refreshSectionBadges();
    }
  });

  form.addEventListener('input', function (event) {
    const target = event.target;
    if (target.id === fields.usenetPort) {
      const primaryTlsCheckbox = document.getElementById(fields.usenetTls);
      if (primaryTlsCheckbox && primaryTlsCheckbox.dataset.tlsManual !== config.flagTrue) {
        primaryTlsCheckbox.checked = target.value.trim() !== config.plainNntpPort;
      }
    } else if (target.dataset.part === suffixes.port) {
      const portBlockCard = target.closest('[data-block-card]');
      const blockTlsCheckbox = portBlockCard
        ? portBlockCard.querySelector('[data-part="' + suffixes.tls + '"]')
        : null;
      if (blockTlsCheckbox && blockTlsCheckbox.dataset.tlsManual !== config.flagTrue) {
        blockTlsCheckbox.checked = target.value.trim() !== config.plainNntpPort;
      }
    }

    const indexerCard = target.closest('[data-indexer-card]');
    if (indexerCard && (target.dataset.part === suffixes.name || target.dataset.part === suffixes.url)) {
      const indexerCards = Array.prototype.slice.call(
        indexerList.querySelectorAll('[data-indexer-card]')
      );
      updateIndexerCardTitle(indexerCard, indexerCards.indexOf(indexerCard) + 1);
    }

    const blockCard = target.closest('[data-block-card]');
    if (blockCard && target.dataset.part === suffixes.host) {
      const blockCards = Array.prototype.slice.call(
        blockList.querySelectorAll('[data-block-card]')
      );
      updateBlockCardTitle(blockCard, blockCards.indexOf(blockCard) + 1);
    }

    if (target.type === 'password') {
      const controls = secretControls(target.closest('.secret-input-wrap'));
      if (controls && controls.clearInput && controls.clearButton && controls.clearButton.hidden) {
        setSecretCleared(controls.clearInput, !target.value.trim());
      }
    }

    const fieldKey = target.id || target.name;
    if (fieldKey) {
      clearFieldError(fieldKey);
      if (fieldKey === fields.nzbcastPassword) clearFieldError(fields.nzbcastPasswordConfirm);
      refreshSectionBadges();
    }
  });

  const CHECK_SVG =
    '<svg viewBox="0 0 16 16" width="16" height="16" fill="none" stroke="currentColor" ' +
    'stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M3.5 8.5L6.5 11.5L12.5 4.5"/></svg>';
  const CROSS_SVG =
    '<svg viewBox="0 0 16 16" width="16" height="16" fill="none" stroke="currentColor" ' +
    'stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">' +
    '<path d="M4 4L12 12M12 4L4 12"/></svg>';

  function bindHealthButtons() {
    const buttons = Array.prototype.slice.call(document.querySelectorAll('[data-health-check]'));
    buttons.forEach(function (button) {
      button.addEventListener('click', function () {
        const endpoint = button.dataset.healthCheck || endpoints.health;
        const icon = button.querySelector('[data-health-icon]');
        button.disabled = true;
        button.title = 'Checking health...';
        if (icon) {
          icon.className = 'health-icon is-loading';
          icon.innerHTML = '';
        }
        fetch(endpoint, { method: 'GET', cache: 'no-store' })
          .then(function (response) {
            return response.text().then(function (body) {
              const statusText = (body || '').trim();
              const healthy = response.ok && statusText.toLowerCase() === 'ok';
              if (icon) {
                icon.className = healthy ? 'health-icon is-ok' : 'health-icon is-fail';
                icon.innerHTML = healthy ? CHECK_SVG : CROSS_SVG;
              }
              button.title = healthy
                ? 'Server is healthy (ok)'
                : ('Server health: ' + (statusText || ('HTTP ' + response.status)));
            });
          })
          .catch(function () {
            if (icon) {
              icon.className = 'health-icon is-fail';
              icon.innerHTML = CROSS_SVG;
            }
            button.title = 'Could not reach server';
          })
          .finally(function () {
            button.disabled = false;
          });
      });
    });
  }

  function formatCount(count, singular) {
    return count === 1 ? ('1 ' + singular) : (count + ' ' + singular + 's');
  }

  /**
   * @param {ResetFailedResult} data
   * @returns {number}
   */
  function renderResetFailed(data) {
    const failedCount = data.failedCount || 0;
    const unavailableCount = data.unavailableCount || 0;
    const hiddenCount = data.hiddenPlayabilityCount || 0;
    const totalMarked = failedCount + unavailableCount + hiddenCount;

    const counts = document.getElementById('failed-counts');
    if (counts) {
      counts.textContent =
        formatCount(failedCount, 'failed release') + ', ' +
        formatCount(unavailableCount, 'unavailable title') + ', ' +
        formatCount(hiddenCount, 'hidden title');
    }

    const telemetryValue = document.getElementById('telemetry-failed-value');
    if (telemetryValue) {
      telemetryValue.textContent = totalMarked + ' marked';
    }

    const telemetrySub = document.getElementById('telemetry-failed-sub');
    if (telemetrySub) {
      telemetrySub.textContent =
        failedCount + ' failed, ' + unavailableCount + ' unavailable, ' + hiddenCount + ' hidden';
    }

    return totalMarked;
  }

  function bindResetFailedButtons() {
    const buttons = Array.prototype.slice.call(document.querySelectorAll('[data-reset-failed]'));
    buttons.forEach(function (button) {
      button.addEventListener('click', function () {
        const endpoint = button.dataset.resetFailed || endpoints.resetFailed;
        const status = document.getElementById('reset-failed-status');
        const quickButton = document.getElementById('quick-reset-failed');
        const telemetrySub = document.getElementById('telemetry-failed-sub');
        const priorDisabled = buttons.map(function (resetButton) { return resetButton.disabled; });

        buttons.forEach(function (resetButton) { resetButton.disabled = true; });
        if (status) {
          status.className = 'test-result';
          status.textContent = 'Clearing...';
        }

        fetch(endpoint, { method: 'POST', cache: 'no-store' })
          .then(function (response) {
            if (!response.ok) throw new Error('HTTP ' + response.status);
            return response.json();
          })
          .then(function (data) {
            const totalMarked = renderResetFailed(data);
            buttons.forEach(function (resetButton) {
              resetButton.disabled = resetButton === quickButton && totalMarked === 0;
            });
            if (status) {
              status.className = 'test-result ok';
              status.textContent = 'Cleared.';
            }
          })
          .catch(function () {
            buttons.forEach(function (resetButton, index) {
              resetButton.disabled = priorDisabled[index];
            });
            if (status) {
              status.className = 'test-result fail';
              status.textContent = 'Could not clear failed releases.';
            }
            if (button === quickButton && telemetrySub) {
              telemetrySub.textContent = 'Could not clear failed releases.';
            }
          });
      });
    });
  }

  /**
   * @param {{
   *   listId: string,
   *   emptyId: string,
   *   clearAllId: string,
   *   statusId: string,
   *   selector: string,
   *   dataKey: string,
   *   fallbackEndpoint: string,
   *   errorMessage: string
   * }} options
   */
  function bindLockClearButtons(options) {
    const list = document.getElementById(options.listId);
    const empty = document.getElementById(options.emptyId);
    const clearAll = document.getElementById(options.clearAllId);
    const status = document.getElementById(options.statusId);
    const buttons = Array.prototype.slice.call(document.querySelectorAll(options.selector));

    function syncEmptyState(remainingCount) {
      const isEmpty = remainingCount === 0;
      if (list) list.hidden = isEmpty;
      if (empty) empty.hidden = !isEmpty;
      if (clearAll) clearAll.disabled = isEmpty;
    }

    buttons.forEach(function (button) {
      button.addEventListener('click', function () {
        const endpoint = button.dataset[options.dataKey] || options.fallbackEndpoint;
        const row = button.closest('.lock-row');
        button.disabled = true;
        if (status) {
          status.className = 'test-result';
          status.textContent = 'Clearing...';
        }
        fetch(endpoint, { method: 'POST', cache: 'no-store' })
          .then(function (response) {
            if (!response.ok) throw new Error('HTTP ' + response.status);
          })
          .then(function () {
            if (row && row.parentNode) {
              row.parentNode.removeChild(row);
            } else if (list) {
              list.innerHTML = '';
            }
            const remaining = list ? list.querySelectorAll('.lock-row').length : 0;
            syncEmptyState(remaining);
            if (status) {
              status.className = 'test-result ok';
              status.textContent = 'Cleared.';
            }
          })
          .catch(function () {
            button.disabled = false;
            if (status) {
              status.className = 'test-result fail';
              status.textContent = options.errorMessage;
            }
          });
      });
    });
  }

  /**
   * @param {HTMLElement | null} textElement
   * @param {HTMLElement | null} badgeElement
   * @param {ResetBlockUsageResult} data
   */
  function renderBlockUsageReset(textElement, badgeElement, data) {
    if (textElement && data.usageText) textElement.textContent = data.usageText;
    if (badgeElement) badgeElement.hidden = true;

    const telemetrySub = document.getElementById('telemetry-block-sub');
    if (telemetrySub && data.telemetrySub) telemetrySub.textContent = data.telemetrySub;

    const telemetryDot = document.getElementById('telemetry-block-dot');
    if (telemetryDot) {
      telemetryDot.hidden = !data.anyQuotaReached;
      telemetryDot.className = data.anyQuotaReached ? 'status-dot is-error' : '';
    }
  }

  function bindResetBlockUsageButtons() {
    const buttons = Array.prototype.slice.call(document.querySelectorAll('[data-reset-block-usage]'));
    buttons.forEach(function (button) {
      button.addEventListener('click', function () {
        const endpoint = button.dataset.resetBlockUsage;
        if (!endpoint) return;

        const container = button.closest('[data-block-usage]');
        const textElement = container ? container.querySelector('[data-block-usage-text]') : null;
        const badgeElement = container ? container.querySelector('[data-block-quota-badge]') : null;
        const statusElement = container ? container.querySelector('[data-block-usage-status]') : null;

        button.disabled = true;
        if (statusElement) {
          statusElement.hidden = true;
          statusElement.textContent = '';
        }

        fetch(endpoint, { method: 'POST', cache: 'no-store' })
          .then(function (response) {
            if (!response.ok) throw new Error('HTTP ' + response.status);
            return response.json();
          })
          .then(function (data) {
            renderBlockUsageReset(textElement, badgeElement, data);
          })
          .catch(function () {
            button.disabled = false;
            if (statusElement) {
              statusElement.hidden = false;
              statusElement.className = 'test-result fail';
              statusElement.textContent = 'Could not reset block usage.';
            }
          });
      });
    });
  }

  let restartPollingCancelled = false;

  function serializeFormState() {
    const entries = [];
    new FormData(form).forEach(function (value, key) {
      entries.push([key, typeof value === 'string' ? value : '']);
    });
    return new URLSearchParams(entries).toString();
  }

  function finishRestartReload(banner, cleanUrl, initialFormState) {
    if (serializeFormState() === initialFormState) {
      window.location.replace(cleanUrl);
      return;
    }
    banner.remove();
    window.history.replaceState(null, '', cleanUrl);
  }

  function watchSavedBannerRestart() {
    const banner = document.querySelector('[data-boot-id]');
    if (!banner) return;

    const initialBootId = (banner.dataset.bootId || '').trim();
    if (!initialBootId || !config.bootIdHeader) return;

    const initialFormState = serializeFormState();
    const pollIntervalMs = 1000;
    const requestTimeoutMs = 4000;
    const maxAttempts = 60;
    let attempts = 0;

    function buildCleanUrl() {
      const url = new URL(window.location.href);
      url.searchParams.delete(config.savedQueryParam);
      return url.pathname + url.search + url.hash;
    }

    function pollHealth() {
      if (restartPollingCancelled || attempts >= maxAttempts) return;
      attempts++;

      const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
      const timeoutId = controller
        ? window.setTimeout(function () { controller.abort(); }, requestTimeoutMs)
        : null;

      fetch(endpoints.health, {
        method: 'GET',
        cache: 'no-store',
        signal: controller ? controller.signal : undefined
      })
        .then(function (response) {
          if (!response.ok) return false;
          const nextBootId = (response.headers.get(config.bootIdHeader) || '').trim();
          if (!nextBootId || nextBootId === initialBootId) return false;
          finishRestartReload(banner, buildCleanUrl(), initialFormState);
          return true;
        })
        .catch(function () {
          return false;
        })
        .then(function (done) {
          if (timeoutId !== null) window.clearTimeout(timeoutId);
          if (!done && !restartPollingCancelled && attempts < maxAttempts) {
            window.setTimeout(pollHealth, pollIntervalMs);
          }
        });
    }

    window.setTimeout(pollHealth, pollIntervalMs);
  }

  function bindDirtySaveBar() {
    const saveBar = document.getElementById('sticky-save');
    if (!saveBar) return;

    const submitButton = saveBar.querySelector('input[type="submit"]');
    const initiallyDirty = saveBar.dataset.initiallyDirty === config.flagTrue;
    renumberIndexers();
    renumberBlocks();
    const initialSnapshot = serializeFormState();

    function updateDirtyState() {
      const dirty = initiallyDirty || serializeFormState() !== initialSnapshot;
      saveBar.hidden = !dirty;
      if (submitButton instanceof HTMLInputElement) {
        submitButton.disabled = !dirty;
      }
    }

    updateDirtyState();
    form.addEventListener('input', updateDirtyState);
    form.addEventListener('change', updateDirtyState);
    form.addEventListener('click', function () {
      window.setTimeout(updateDirtyState, 0);
    });
    window.addEventListener('pageshow', updateDirtyState);
  }

  syncAllSecretWraps();
  window.addEventListener('pageshow', syncAllSecretWraps);
  bindDirtySaveBar();
  bindHealthButtons();
  bindResetFailedButtons();
  bindLockClearButtons({
    listId: 'release-group-list',
    emptyId: 'release-group-empty',
    clearAllId: 'clear-all-release-groups',
    statusId: 'release-group-status',
    selector: '[data-clear-release-groups]',
    dataKey: 'clearReleaseGroups',
    fallbackEndpoint: endpoints.clearReleaseGroups,
    errorMessage: 'Could not clear release group lock.'
  });
  bindLockClearButtons({
    listId: 'track-selection-list',
    emptyId: 'track-selection-empty',
    clearAllId: 'clear-all-track-selections',
    statusId: 'track-selection-status',
    selector: '[data-clear-track-selections]',
    dataKey: 'clearTrackSelections',
    fallbackEndpoint: endpoints.clearTrackSelections,
    errorMessage: 'Could not clear track preference.'
  });
  bindResetBlockUsageButtons();
  watchSavedBannerRestart();

  form.addEventListener('submit', function () {
    restartPollingCancelled = true;
    renumberIndexers();
    renumberBlocks();
  });
})();
