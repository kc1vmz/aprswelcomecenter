const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const { JSDOM } = require('jsdom');

test('center statistics opens for saved centers and keeps disabled history accessible', async () => {
    const read = name => readFileSync('src/main/resources/static/' + name, 'utf8');
    const dom = new JSDOM(read('index.html'), { runScripts: 'outside-only' });
    const w = dom.window;
    const id = key => w.document.getElementById(key);
    const tick = () => new Promise(resolve => setImmediate(resolve));
    try {
        w.aprswcI18n = { mark: key => key };
        w.requestJson = async url => ({
            enabled: false, more: false,
            rows: [url.includes('/visits?') ? { COMPLETED_VISITS: 3 } :
                url.includes('/points-of-interest?') ?
                    { AVAILABLE_SECONDS: 90061, UNAVAILABLE_SECONDS: 2354, CLOSED_SECONDS: 0 } :
                url.includes('/stations?') ? { STATION: 'W1ABC-7' } : { STATIONS: 1 }]
        });
        id('statistics-dialog').showModal = () => {};
        w.eval(read('statistics.js') + '\nwindow.stats = centerStatistics;');
        w.stats.reset(null);
        assert.equal(id('center-statistics').hidden, true);
        w.stats.reset({ id: 'id', callsign: 'W1ABC', name: 'Test', statisticsEnabled: false });
        assert.equal(id('center-statistics').hidden, false);
        id('center-statistics').click();
        await tick();
        assert.match(id('stats-collection').textContent, /disabled/);
        assert.match(id('stats-summary').textContent, /COMPLETED_VISITS3/);
        id('stats-tabs').querySelector('[data-tab="stations"]').click();
        await tick();
        assert.match(id('stats-results').textContent, /W1ABC-7/);
        id('stats-tabs').querySelector('[data-tab="points-of-interest"]').click();
        await tick();
        assert.deepEqual(Array.from(id('stats-results').querySelectorAll('td'), cell => cell.textContent),
            ['1d 1h 1m 1s', '0d 0h 39m 14s', '0d 0h 0m 0s']);
    } finally {
        w.close();
    }
});
