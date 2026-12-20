const centerMigration = (() => {
    const el = id => document.getElementById(id);
    const mark = aprswcI18n.mark;
    const dialog = el('migration-dialog');
    const action = el('migration-action');
    const message = el('migration-message');
    const file = el('migration-file');
    const endpoint = '/api/v1/welcome-centers/exportData';
    let dirty = false;
    for (const type of ['input', 'change']) {
        el('center-form').addEventListener(type, () => { dirty = true; });
    }
    el('export-center').onclick = async () => {
        const status = el('form-message');
        const fields = el('center-form').elements;
        const saved = welcomeCenters.get(editingCenterId);
        if (dirty || fields.symbolId.value !== saved.symbolId || fields.symbolCode.value !== saved.symbolCode) {
            status.textContent = mark('migration.save');
            return;
        }
        try {
            const data = await requestJson('/api/v1/welcome-centers/' + editingCenterId + '/exportData');
            const link = document.createElement('a');
            link.href = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], {type: 'application/json'}));
            link.download = data.welcomeCenter.callsign + '-welcome-center.json';
            link.click();
            setTimeout(() => URL.revokeObjectURL(link.href), 1000);
        } catch (error) { status.textContent = error.message; }
    };
    function summary(r) {
        el('migration-summary').textContent = mark('migration.summary', [r.name, r.callsign, r.regions, r.policies, r.points]);
        el('migration-warning').textContent = [
            r.expired && mark('migration.expired', [r.expired]),
            r.topics && mark('migration.topics', [r.topics])
        ].filter(Boolean).join(' ');
    }
    function busy(value) {
        dialog.querySelectorAll('button').forEach(button => button.disabled = value);
    }
    dialog.oncancel = event => { if (action.disabled) event.preventDefault(); };
    dialog.onclose = () => { action.onclick = null; };
    el('migration-select').onclick = () => file.click();
    file.onchange = async () => {
        const selected = file.files[0];
        if (!selected) return;
        file.value = '';
        el('migration-title').textContent = mark('migration.select');
        el('migration-summary').textContent = '';
        el('migration-warning').textContent = '';
        message.textContent = mark('migration.check');
        action.hidden = true;
        dialog.showModal();
        busy(true);
        try {
            const body = await selected.text();
            JSON.parse(body);
            const send = suffix => requestJson(endpoint + suffix, {
                method: 'POST', headers: {'Content-Type': 'application/json'}, body
            });
            summary(await send('/validation'));
            message.textContent = mark('migration.preview');
            action.hidden = false;
            action.textContent = mark('migration.import');
            action.onclick = async () => {
                busy(true);
                try {
                    const result = await send('');
                    action.hidden = true;
                    summary(result);
                    el('migration-title').textContent = mark('migration.done');
                    message.textContent = mark('migration.review');
                    await refreshWelcomeCenters();
                    action.textContent = mark('migration.edit');
                    action.onclick = () => { dialog.close(); openEditDialog(result.id); };
                    action.hidden = false;
                } catch (error) {
                    if (action.hidden) message.textContent += ' ' + mark('migration.refresh');
                    else message.textContent = error.message;
                } finally { busy(false); }
            };
        } catch (error) {
            message.textContent = error instanceof SyntaxError ? mark('api.INVALID_MIGRATION') : error.message;
        } finally { busy(false); }
    };
    return {reset(id) { dirty = false; el('export-center').hidden = !id; }};
})();
