(function () {
  var configElement = document.getElementById('settings-config');
  var form = document.getElementById('settings-form');
  if (!configElement || !form) return;

  var config = JSON.parse(configElement.textContent || '{}');
  var prefixes = config.prefixes;
  var suffixes = config.suffixes;
  var limits = config.limits;
  var endpoints = config.endpoints;
  var fields = config.fields;

  var railLinks = Array.prototype.slice.call(document.querySelectorAll('[data-rail-link]'));
  var sectionCards = Array.prototype.slice.call(document.querySelectorAll('section.settings-card[id]'));
  var activeSectionId = null;

  function setActiveRail(sectionId) {
    if (sectionId === activeSectionId) return;
    activeSectionId = sectionId;
    railLinks.forEach(function (link) {
      var active = link.dataset.railLink === sectionId;
      link.classList.toggle('active', active);
      if (active) {
        link.setAttribute('aria-current', 'true');
        var rail = link.parentElement;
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
    var visibleSections = {};

    function updateRailFromVisible() {
      var atBottom = window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 2;
      if (atBottom) {
        var lastSection = sectionCards[sectionCards.length - 1];
        if (lastSection && lastSection.id) setActiveRail(lastSection.id);
        return;
      }
      for (var i = 0; i < sectionCards.length; i++) {
        var sectionId = sectionCards[i].id;
        if (sectionId && visibleSections[sectionId]) {
          setActiveRail(sectionId);
          return;
        }
      }
    }

    var railObserver = new IntersectionObserver(function (entries) {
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
    var container = errorElement.closest('.field-group') || errorElement;
    var detailsParent = container.closest('details');
    if (detailsParent) detailsParent.open = true;
    var section = container.closest('section.settings-card[id]');
    if (section && section.id) setActiveRail(section.id);
    if (typeof container.scrollIntoView === 'function') {
      container.scrollIntoView({ block: 'center' });
    }
    var focusTarget = container.querySelector('input:not([type="hidden"]), select');
    if (focusTarget && typeof focusTarget.focus === 'function') {
      focusTarget.focus({ preventScroll: true });
    }
  }

  if (document.getElementById('server-error-banner')) {
    var firstError = Array.prototype.slice.call(form.querySelectorAll('[data-error-for]')).find(function (el) {
      return !el.hidden && el.textContent.trim().length > 0;
    });
    revealAndScrollToError(firstError);
  }

  var indexerList = document.getElementById('indexer-list');
  var indexerTemplate = document.getElementById('indexer-template');
  var addIndexerButton = document.getElementById('add-indexer');
  var blockList = document.getElementById('block-list');
  var blockTemplate = document.getElementById('block-template');
  var addBlockButton = document.getElementById('add-block');
  var blocksEmpty = document.getElementById('blocks-empty');

  function indexerPrefix(slot) {
    return slot === 1 ? prefixes.indexer : prefixes.indexer + slot + '_';
  }

  function blockPrefix(slot) {
    return prefixes.block + slot + '_';
  }

  function setFieldAriaError(group, errorId, isInvalid) {
    if (!group) return;
    var controls = group.matches('fieldset')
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
    var errorElement = form.querySelector('[data-error-for="' + fieldName + '"]');
    if (!errorElement) return;
    errorElement.textContent = '';
    errorElement.hidden = true;
    var group = errorElement.closest('.field-group') || errorElement.closest('label');
    if (group) {
      group.classList.remove('field-invalid');
      setFieldAriaError(group, errorElement.id, false);
    }
  }

  function setFieldError(fieldName, message) {
    var errorElement = form.querySelector('[data-error-for="' + fieldName + '"]');
    if (!errorElement) return;
    if (!errorElement.id) errorElement.id = 'error-' + fieldName;
    errorElement.textContent = message;
    errorElement.hidden = false;
    var group = errorElement.closest('.field-group') || errorElement.closest('label');
    if (group) {
      group.classList.add('field-invalid');
      setFieldAriaError(group, errorElement.id, true);
    }
  }

  function refreshSectionBadges() {
    sectionCards.forEach(function (section) {
      var badge = document.querySelector('[data-rail-error="' + section.id + '"]');
      if (!badge) return;
      var count = 0;
      section.querySelectorAll('[data-error-for]').forEach(function (element) {
        if (!element.hidden && element.textContent.trim().length > 0) count++;
      });
      badge.hidden = count === 0;
      badge.textContent = String(count);
    });
  }

  function updateIndexerCardTitle(card, slot) {
    var titleElement = card.querySelector('[data-card-title]');
    if (!titleElement) return;
    var nameInput = card.querySelector('[data-part="' + suffixes.name + '"]');
    var urlInput = card.querySelector('[data-part="' + suffixes.url + '"]');
    var name = nameInput ? nameInput.value.trim() : '';
    var url = urlInput ? urlInput.value.trim() : '';
    titleElement.textContent = name || url || ('Indexer #' + slot);
  }

  function updateBlockCardTitle(card, slot) {
    var titleElement = card.querySelector('[data-card-title]');
    if (!titleElement) return;
    var hostInput = card.querySelector('[data-part="' + suffixes.host + '"]');
    var host = hostInput ? hostInput.value.trim() : '';
    titleElement.textContent = host || ('Block Server #' + slot);
  }

  function updateCardListButtonStates(list, cardSelector, removeSelector, emptyElement) {
    if (!list) return [];
    var cards = Array.prototype.slice.call(list.querySelectorAll(cardSelector));
    if (emptyElement) emptyElement.hidden = cards.length > 0;
    cards.forEach(function (card, index) {
      var moveUpButton = card.querySelector('[data-move-up]');
      var moveDownButton = card.querySelector('[data-move-down]');
      if (moveUpButton) moveUpButton.disabled = index === 0;
      if (moveDownButton) moveDownButton.disabled = index === cards.length - 1;
      if (removeSelector) {
        var removeButton = card.querySelector(removeSelector);
        if (removeButton) removeButton.disabled = cards.length <= 1;
      }
    });
    return cards;
  }

  function renumberCardList(options) {
    var cards = updateCardListButtonStates(
      options.list,
      options.cardSelector,
      options.removeSelector,
      options.emptyElement
    );
    cards.forEach(function (card, index) {
      var slot = index + 1;
      var prefix = options.prefixForSlot(slot);
      var badge = card.querySelector('[data-priority]');
      if (badge) badge.textContent = '#' + slot;
      options.updateTitle(card, slot);

      options.parts.forEach(function (part) {
        var element = card.querySelector('[data-part="' + part + '"]');
        if (element) {
          element.name = prefix + part;
          if (part !== suffixes.sourceSlot) element.id = prefix + part;
        }
        var hiddenSel = '[data-part="' + part + config.hiddenPartSuffix + '"]';
        var hiddenInput = card.querySelector(hiddenSel);
        if (hiddenInput) hiddenInput.name = prefix + part;
        var labelElement = card.querySelector('[data-for-part="' + part + '"]');
        if (labelElement) labelElement.htmlFor = prefix + part;
        var errorElement = card.querySelector('[data-error-part="' + part + '"]');
        if (errorElement) {
          errorElement.dataset.errorFor = prefix + part;
          errorElement.id = 'error-' + prefix + part;
          if (element && !errorElement.hidden && errorElement.textContent.trim().length > 0) {
            element.setAttribute('aria-describedby', errorElement.id);
          }
        }
      });

      var clearCheckbox = card.querySelector('[data-part="' + options.clearPart + '"]');
      if (clearCheckbox) {
        clearCheckbox.name = prefixes.clear + prefix + options.clearSuffix;
        clearCheckbox.id = prefixes.clear + prefix + options.clearSuffix;
        clearCheckbox.dataset.clearTarget = prefix + options.clearSuffix;
      }
      var clearLabelElement = card.querySelector('[data-for-part="' + options.clearPart + '"]');
      if (clearLabelElement) clearLabelElement.htmlFor = prefixes.clear + prefix + options.clearSuffix;
    });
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
      clearPart: suffixes.clearApiKey,
      clearSuffix: suffixes.apiKey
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
      var clone = indexerTemplate.content.firstElementChild.cloneNode(true);
      indexerList.appendChild(clone);
      renumberIndexers();
      clearFieldError(config.indexersErrorField);
      refreshSectionBadges();
      var urlInput = clone.querySelector('[data-part="' + suffixes.url + '"]');
      if (urlInput) urlInput.focus();
    });
  }

  if (addBlockButton && blockTemplate && blockList) {
    addBlockButton.addEventListener('click', function () {
      var clone = blockTemplate.content.firstElementChild.cloneNode(true);
      blockList.appendChild(clone);
      renumberBlocks();
      var hostInput = clone.querySelector('[data-part="' + suffixes.host + '"]');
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
    var number = Number(raw);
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
    var target = event.target;
    var moveUpButton = target.closest('[data-move-up]');
    if (moveUpButton) {
      var indexerUpCard = moveUpButton.closest('[data-indexer-card]');
      if (indexerUpCard) moveCard(indexerUpCard, indexerUpCard.previousElementSibling, renumberIndexers);
      var blockUpCard = moveUpButton.closest('[data-block-card]');
      if (blockUpCard) moveCard(blockUpCard, blockUpCard.previousElementSibling, renumberBlocks);
      return;
    }

    var moveDownButton = target.closest('[data-move-down]');
    if (moveDownButton) {
      var indexerDownCard = moveDownButton.closest('[data-indexer-card]');
      if (indexerDownCard && indexerDownCard.nextElementSibling) {
        moveCard(indexerDownCard.nextElementSibling, indexerDownCard, renumberIndexers);
      }
      var blockDownCard = moveDownButton.closest('[data-block-card]');
      if (blockDownCard && blockDownCard.nextElementSibling) {
        moveCard(blockDownCard.nextElementSibling, blockDownCard, renumberBlocks);
      }
      return;
    }

    var removeIndexerButton = target.closest('[data-remove-indexer]');
    if (removeIndexerButton) {
      var remainingCards = indexerList.querySelectorAll('[data-indexer-card]');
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

    var removeBlockButton = target.closest('[data-remove-block]');
    if (removeBlockButton) {
      removeBlockButton.closest('[data-block-card]').remove();
      renumberBlocks();
      refreshSectionBadges();
      return;
    }

    var testTmdbButton = target.closest('[data-test="' + config.testKinds.tmdb + '"]');
    if (testTmdbButton) {
      var tokenInput = document.getElementById(fields.tmdbReadToken);
      var typedToken = tokenInput ? tokenInput.value.trim() : '';
      var hasSavedToken = tokenInput && tokenInput.dataset.hasSaved === config.flagTrue;
      runTest(
        testTmdbButton,
        document.getElementById('test-result-tmdb'),
        endpoints.testTmdb,
        { token: typedToken ? tokenInput.value : null, useSaved: !typedToken && hasSavedToken }
      );
      return;
    }

    var testOmdbButton = target.closest('[data-test="' + config.testKinds.omdb + '"]');
    if (testOmdbButton) {
      var omdbInput = document.getElementById(fields.omdbApiKey);
      var clearOmdbCheckbox = document.getElementById(fields.omdbApiKeyClear);
      var omdbCleared = Boolean(clearOmdbCheckbox && clearOmdbCheckbox.checked);
      var omdbTyped = omdbInput ? omdbInput.value.trim() : '';
      var omdbHasSaved = omdbInput && omdbInput.dataset.hasSaved === config.flagTrue;
      runTest(
        testOmdbButton,
        document.getElementById('test-result-omdb'),
        endpoints.testOmdb,
        {
          apiKey: omdbCleared ? null : (omdbTyped ? omdbInput.value : null),
          useSaved: !omdbCleared && !omdbTyped && omdbHasSaved
        }
      );
      return;
    }

    var testIndexerButton = target.closest('[data-test-indexer]');
    if (testIndexerButton) {
      renumberIndexers();
      var testIndexerCard = testIndexerButton.closest('[data-indexer-card]');
      var indexerResultElement = testIndexerCard.querySelector('[data-test-result]');
      var indexerUrl = testIndexerCard.querySelector('[data-part="' + suffixes.url + '"]').value.trim();
      var indexerKeyInput = testIndexerCard.querySelector('[data-part="' + suffixes.apiKey + '"]');
      var indexerClearCheckbox = testIndexerCard.querySelector('[data-part="' + suffixes.clearApiKey + '"]');
      var indexerCleared = Boolean(indexerClearCheckbox && indexerClearCheckbox.checked);
      var indexerTypedKey = indexerKeyInput ? indexerKeyInput.value : '';
      var indexerHasSaved = testIndexerCard.dataset.savedHasKey === config.flagTrue;
      var indexerSourceRaw = testIndexerCard.querySelector('[data-part="' + suffixes.sourceSlot + '"]').value.trim();
      var indexerSavedSlot = (!indexerCleared && indexerHasSaved && /^\d+$/.test(indexerSourceRaw))
        ? Number(indexerSourceRaw)
        : null;
      var indexerTimeoutInput = testIndexerCard.querySelector('[data-part="' + suffixes.timeout + '"]');
      var indexerTimeoutRaw = indexerTimeoutInput ? indexerTimeoutInput.value.trim() : '';
      var indexerTimeout = parseOptionalInteger(
        indexerTimeoutRaw,
        limits.minIndexerTimeoutSeconds,
        limits.maxIndexerTimeoutSeconds,
        indexerTimeoutInput ? indexerTimeoutInput.id : '',
        'Timeout must be between ' + limits.minIndexerTimeoutSeconds + ' and ' +
          limits.maxIndexerTimeoutSeconds + ' seconds.',
        indexerResultElement
      );
      if (indexerTimeout === false) return;
      runTest(
        testIndexerButton,
        indexerResultElement,
        endpoints.testIndexer,
        {
          url: indexerUrl,
          apiKey: indexerCleared ? null : (indexerTypedKey.trim() ? indexerTypedKey : null),
          savedSlot: indexerSavedSlot,
          timeoutSeconds: indexerTimeout
        }
      );
      return;
    }

    var testUsenetPrimaryButton = target.closest('[data-test-usenet="' + config.testKinds.primaryUsenet + '"]');
    if (testUsenetPrimaryButton) {
      var primaryResultElement = document.getElementById('test-result-usenet-primary');
      var primaryHost = document.getElementById(fields.usenetHost).value.trim();
      var primaryPortRaw = document.getElementById(fields.usenetPort).value.trim();
      var primaryPort = parseOptionalInteger(
        primaryPortRaw,
        limits.minPort,
        limits.maxPort,
        fields.usenetPort,
        'Port must be a whole number from ' + limits.minPort + ' to ' + limits.maxPort + '.',
        primaryResultElement
      );
      if (primaryPort === false) return;
      var primaryTls = document.getElementById(fields.usenetTls).checked;
      var primaryUsername = document.getElementById(fields.usenetUser).value;
      var primaryPasswordInput = document.getElementById(fields.usenetPass);
      var primaryPassword = primaryPasswordInput ? primaryPasswordInput.value : '';
      var primaryClearCheckbox = document.getElementById(fields.usenetPassClear);
      var primaryCleared = Boolean(primaryClearCheckbox && primaryClearCheckbox.checked);
      var primaryHasSaved = primaryPasswordInput && primaryPasswordInput.dataset.hasSaved === config.flagTrue;
      var useSavedPrimary = !primaryCleared && !primaryPassword.trim() && primaryHasSaved;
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

    var testUsenetBlockButton = target.closest('[data-test-block]');
    if (testUsenetBlockButton) {
      renumberBlocks();
      var testBlockCard = testUsenetBlockButton.closest('[data-block-card]');
      var blockResultElement = testBlockCard.querySelector('[data-test-result]');
      var blockHost = testBlockCard.querySelector('[data-part="' + suffixes.host + '"]').value.trim();
      var blockPortInput = testBlockCard.querySelector('[data-part="' + suffixes.port + '"]');
      var blockPortRaw = blockPortInput ? blockPortInput.value.trim() : '';
      var blockPort = parseOptionalInteger(
        blockPortRaw,
        limits.minPort,
        limits.maxPort,
        blockPortInput ? blockPortInput.id : '',
        'Port must be a whole number from ' + limits.minPort + ' to ' + limits.maxPort + '.',
        blockResultElement
      );
      if (blockPort === false) return;
      var blockTls = testBlockCard.querySelector('[data-part="' + suffixes.tls + '"]').checked;
      var blockUsername = testBlockCard.querySelector('[data-part="' + suffixes.user + '"]').value;
      var blockPasswordInput = testBlockCard.querySelector('[data-part="' + suffixes.pass + '"]');
      var blockPassword = blockPasswordInput ? blockPasswordInput.value : '';
      var blockClearCheckbox = testBlockCard.querySelector('[data-part="' + suffixes.clearPass + '"]');
      var blockCleared = Boolean(blockClearCheckbox && blockClearCheckbox.checked);
      var blockHasSaved = testBlockCard.dataset.savedHasPass === config.flagTrue;
      var blockSourceRaw = testBlockCard.querySelector('[data-part="' + suffixes.sourceSlot + '"]').value.trim();
      var blockSavedSlot = (!blockCleared && !blockPassword.trim() && blockHasSaved && /^\d+$/.test(blockSourceRaw))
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
        var data = responsePayload.data || {};
        var suffix = typeof data.latencyMs === 'number' ? ' (' + data.latencyMs + ' ms)' : '';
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
    var target = event.target;
    if (target.id === fields.usenetTls || target.dataset.part === suffixes.tls) {
      target.dataset.tlsManual = config.flagTrue;
      return;
    }
    if (target.dataset.part === suffixes.enabled && indexerList && target.closest('[data-indexer-card]')) {
      var enabledSel = '[data-indexer-card] [data-part="' + suffixes.enabled + '"]';
      var anyEnabled = Array.prototype.slice.call(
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
      return;
    }
    if (target.type !== 'checkbox' || !target.dataset.clearTarget || !target.checked) return;
    var group = target.closest('.field-group');
    var secretInput = (group && group.querySelector('input[type="password"]')) ||
      document.getElementById(target.dataset.clearTarget);
    if (secretInput) secretInput.value = '';
  });

  form.addEventListener('input', function (event) {
    var target = event.target;
    if (target.id === fields.usenetPort) {
      var primaryTlsCheckbox = document.getElementById(fields.usenetTls);
      if (primaryTlsCheckbox && primaryTlsCheckbox.dataset.tlsManual !== config.flagTrue) {
        primaryTlsCheckbox.checked = target.value.trim() !== config.plainNntpPort;
      }
    } else if (target.dataset.part === suffixes.port) {
      var portBlockCard = target.closest('[data-block-card]');
      var blockTlsCheckbox = portBlockCard
        ? portBlockCard.querySelector('[data-part="' + suffixes.tls + '"]')
        : null;
      if (blockTlsCheckbox && blockTlsCheckbox.dataset.tlsManual !== config.flagTrue) {
        blockTlsCheckbox.checked = target.value.trim() !== config.plainNntpPort;
      }
    }

    var indexerCard = target.closest('[data-indexer-card]');
    if (indexerCard && (target.dataset.part === suffixes.name || target.dataset.part === suffixes.url)) {
      var indexerCards = Array.prototype.slice.call(
        indexerList.querySelectorAll('[data-indexer-card]')
      );
      updateIndexerCardTitle(indexerCard, indexerCards.indexOf(indexerCard) + 1);
    }

    var blockCard = target.closest('[data-block-card]');
    if (blockCard && target.dataset.part === suffixes.host) {
      var blockCards = Array.prototype.slice.call(
        blockList.querySelectorAll('[data-block-card]')
      );
      updateBlockCardTitle(blockCard, blockCards.indexOf(blockCard) + 1);
    }

    if (target.type === 'password' && target.value.length > 0) {
      var clearCheckbox = document.getElementById(prefixes.clear + target.id);
      var group = target.closest('.field-group');
      if (!clearCheckbox && group) {
        clearCheckbox = group.querySelector('input[type="checkbox"][data-clear-target]');
      }
      if (clearCheckbox && clearCheckbox.checked) clearCheckbox.checked = false;
    }

    var fieldKey = target.id || target.name;
    if (fieldKey) {
      clearFieldError(fieldKey);
      if (fieldKey === fields.nzbcastPassword) clearFieldError(fields.nzbcastPasswordConfirm);
      refreshSectionBadges();
    }
  });

  var CHECK_SVG =
    '<svg viewBox="0 0 16 16" width="16" height="16" fill="none" stroke="currentColor" ' +
    'stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M3.5 8.5L6.5 11.5L12.5 4.5"/></svg>';
  var CROSS_SVG =
    '<svg viewBox="0 0 16 16" width="16" height="16" fill="none" stroke="currentColor" ' +
    'stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">' +
    '<path d="M4 4L12 12M12 4L4 12"/></svg>';

  function bindHealthButtons() {
    var buttons = Array.prototype.slice.call(document.querySelectorAll('[data-health-check]'));
    buttons.forEach(function (button) {
      button.addEventListener('click', function () {
        var endpoint = button.dataset.healthCheck || endpoints.health;
        var icon = button.querySelector('[data-health-icon]');
        button.disabled = true;
        button.title = 'Checking health...';
        if (icon) {
          icon.className = 'health-icon is-loading';
          icon.innerHTML = '';
        }
        fetch(endpoint, { method: 'GET', cache: 'no-store' })
          .then(function (response) {
            return response.text().then(function (body) {
              var statusText = (body || '').trim();
              var healthy = response.ok && statusText.toLowerCase() === 'ok';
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

  function bindResetFailedButton() {
    var button = document.querySelector('[data-reset-failed]');
    if (!button) return;
    button.addEventListener('click', function () {
      var endpoint = button.dataset.resetFailed || endpoints.resetFailed;
      var counts = document.getElementById('failed-counts');
      var status = document.getElementById('reset-failed-status');
      button.disabled = true;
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
          var failedCount = data.failedCount || 0;
          var unavailableCount = data.unavailableCount || 0;
          var hiddenCount = data.hiddenPlayabilityCount || 0;
          if (counts) {
            counts.textContent =
              formatCount(failedCount, 'failed release') + ', ' +
              formatCount(unavailableCount, 'unavailable title') + ', ' +
              formatCount(hiddenCount, 'hidden title');
          }
          var telemetryValue = document.getElementById('telemetry-failed-value');
          if (telemetryValue) {
            telemetryValue.textContent = (failedCount + unavailableCount + hiddenCount) + ' marked';
          }
          var telemetrySub = document.getElementById('telemetry-failed-sub');
          if (telemetrySub) {
            telemetrySub.textContent =
              failedCount + ' failed, ' + unavailableCount + ' unavailable, ' + hiddenCount + ' hidden';
          }
          if (status) {
            status.className = 'test-result ok';
            status.textContent = 'Cleared.';
          }
        })
        .catch(function () {
          if (status) {
            status.className = 'test-result fail';
            status.textContent = 'Could not clear failed releases.';
          }
        })
        .finally(function () {
          button.disabled = false;
        });
    });
  }

  function bindReleaseGroupClearButtons() {
    var list = document.getElementById('release-group-list');
    var empty = document.getElementById('release-group-empty');
    var clearAll = document.getElementById('clear-all-release-groups');
    var status = document.getElementById('release-group-status');
    var buttons = Array.prototype.slice.call(document.querySelectorAll('[data-clear-release-groups]'));

    function syncEmptyState(remainingCount) {
      var isEmpty = remainingCount === 0;
      if (list) list.hidden = isEmpty;
      if (empty) empty.hidden = !isEmpty;
      if (clearAll) clearAll.disabled = isEmpty;
    }

    buttons.forEach(function (button) {
      button.addEventListener('click', function () {
        var endpoint = button.dataset.clearReleaseGroups || endpoints.clearReleaseGroups;
        var row = button.closest('.lock-row');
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
            var remaining = list ? list.querySelectorAll('.lock-row').length : 0;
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
              status.textContent = 'Could not clear release group lock.';
            }
          });
      });
    });
  }

  function renderBlockUsageReset(textElement, badgeElement, data) {
    if (textElement && data.usageText) textElement.textContent = data.usageText;
    if (badgeElement) badgeElement.hidden = true;

    var telemetrySub = document.getElementById('telemetry-block-sub');
    if (telemetrySub && data.telemetrySub) telemetrySub.textContent = data.telemetrySub;

    var telemetryDot = document.getElementById('telemetry-block-dot');
    if (telemetryDot) {
      telemetryDot.hidden = !data.anyQuotaReached;
      telemetryDot.className = data.anyQuotaReached ? 'status-dot is-error' : '';
    }
  }

  function bindResetBlockUsageButtons() {
    var buttons = Array.prototype.slice.call(document.querySelectorAll('[data-reset-block-usage]'));
    buttons.forEach(function (button) {
      button.addEventListener('click', function () {
        var endpoint = button.dataset.resetBlockUsage;
        if (!endpoint) return;

        var container = button.closest('[data-block-usage]');
        var textElement = container ? container.querySelector('[data-block-usage-text]') : null;
        var badgeElement = container ? container.querySelector('[data-block-quota-badge]') : null;
        var statusElement = container ? container.querySelector('[data-block-usage-status]') : null;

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

  bindHealthButtons();
  bindResetFailedButton();
  bindReleaseGroupClearButtons();
  bindResetBlockUsageButtons();

  form.addEventListener('submit', function () {
    renumberIndexers();
    renumberBlocks();
  });
})();
