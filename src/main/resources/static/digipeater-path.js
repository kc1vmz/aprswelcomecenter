globalThis.digiPaths = (() => {
    const el = id => document.getElementById(id);
    const mark = key => aprswcI18n.mark('path.' + key);
    const editors = new Map();
    let current, previewNumber = 0;
    for (const key of ['center', 'poi', 'station']) {
        const group = document.createElement('fieldset');
        const title = document.createElement('legend');
        title.textContent = mark('title');
        const mode = document.createElement('select');
        mode.setAttribute('aria-label', mark('title'));
        for (const id of ['DEFAULT', 'DIRECT', 'CUSTOM']) mode.add(new Option(mark(id), id));
        const custom = document.createElement('input');
        custom.placeholder = 'WIDE1-1,WIDE2-1';
        custom.maxLength = 80;
        custom.setAttribute('aria-label', mark('CUSTOM'));
        const update = () => {
            custom.hidden = custom.disabled = mode.value !== 'CUSTOM';
            custom.required = !custom.disabled;
        };
        mode.onchange = update;
        group.append(title, mode, custom);
        el(key + '-path').append(group);
        editors.set(key, {mode, custom, update});
        update();
    }
    function load(key, data) {
        const {mode, custom, update} = editors.get(key);
        mode.value = data?.mode || 'DEFAULT';
        custom.value = data?.path || '';
        update();
    }
    function value(key) {
        const {mode, custom} = editors.get(key);
        return {mode: mode.value, path: mode.value === 'CUSTOM' ? custom.value : null};
    }
    function station(data) {
        current = data;
        el('station-routing').hidden = !data;
        const path = data?.pathOverride;
        el('station-path-value').textContent = path?.path || mark(path?.mode || 'DEFAULT');
    }
    const dialog = el('station-path-dialog');
    el('edit-station-path').onclick = () => {
        load('station', current.pathOverride);
        el('station-path-error').textContent = '';
        dialog.showModal();
    };
    dialog.querySelectorAll('[data-path-close]').forEach(button => button.onclick = () => dialog.close());
    el('station-path-form').onsubmit = async event => {
        event.preventDefault();
        const id = current.id;
        const save = event.currentTarget.querySelector('[type=submit]');
        save.disabled = true;
        try {
            const result = await requestJson('/api/v1/stations/' + id + '/digipeater-path', {
                method: 'PUT', headers: {'Content-Type': 'application/json'}, body: JSON.stringify(value('station'))
            });
            if (current?.id === id) { station(result); dialog.close(); }
        } catch (error) { el('station-path-error').textContent = error.message; }
        finally { save.disabled = false; }
    };
    function preview(select, eligible) {
        select.onchange = async () => {
            const seq = ++previewNumber;
            const output = el('effective-path');
            output.textContent = '';
            if (!current || !eligible.length) return;
            let config = eligible.find(e => e.configuration.id === select.value)?.configuration;
            if (!select.value) {
                const ids = await requestJson('/api/v1/stations/' + current.id + '/heard-routes').catch(() => []);
                if (seq !== previewNumber) return;
                config = ids.map(id => eligible.find(e => e.configuration.id === id)?.configuration).find(Boolean);
            }
            if (!config) { output.textContent = mark('unavailable'); return; }
            const override = current.pathOverride;
            const path = config.type === 'APRS_IS' ? 'TCPIP*' : override?.mode === 'DIRECT' ? ''
                : override?.mode === 'CUSTOM' ? override.path : config.digiPath;
            output.textContent = mark('title') + ' — ' + (path || mark('DIRECT'));
            if (path && ['KISS_TCP','KISS_SERIAL','KENWOOD_SERIAL'].includes(config.type)
                    && path.split(',').some(hop => !/^[A-Z0-9]{1,6}(-([0-9]|1[0-5]))?$/i.test(hop.trim())))
                output.append(' ', mark('unsupported'));
        };
        select.onchange();
    }
    return {load, value, station, preview};
})();
