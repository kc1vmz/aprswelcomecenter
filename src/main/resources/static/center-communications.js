const centerCommunications = (() => {
    const $ = selector => document.querySelector(selector);
    let version = 0, ready = false, sequence = 0;
    let configurations = [];
    function update() {
        const selected = $("#center-communication-mode").value === "SELECTED";
        $("#center-communication-options").hidden = !selected;
        const checked = [...$("#center-communication-options").querySelectorAll("input:checked")];
        const callsign = $('#center-form input[name="callsign"]').value;
        const incompatible = /^[A-Z0-9]{3,9}(?:-[A-Z0-9]{1,2})?$/i.test(callsign) && callsign.length <= 9
            && !/^[A-Z0-9]{1,6}(?:-(?:[0-9]|1[0-5]))?$/i.test(callsign)
            ? configurations.filter(c => ["KISS_TCP", "KISS_SERIAL", "KENWOOD_SERIAL"].includes(c.type)
                && (!selected || checked.some(input => input.dataset.instanceId === c.id)))
            : [];
        const labels = incompatible.map(c => c.label).join(", ");
        $("#center-communication-warning").textContent = selected && !checked.length
            ? (globalThis.aprswcI18n?.mark("no-communication-methods-selected-this-welcome-c.9dfcd2a2") ?? "No communication methods selected. This Welcome Center will not communicate.")
            : labels ? (globalThis.aprswcI18n?.mark("center.callsign-incompatible-routes", [labels])
                ?? `These methods will skip transmissions for this callsign because it cannot be encoded in AX.25: ${labels}`) : "";
    }
    async function load(center) {
        const request = ++sequence;
        ready = false;
        $("#save-center").disabled = true;
        $("#center-communication-mode").value = center?.communicationMode || "ALL";
        version = center?.routingVersion || 0;
        $("#center-communication-options").replaceChildren();
        configurations = [];
        $("#center-communication-message").textContent = (globalThis.aprswcI18n?.mark("loading-communication-methods.51079dfb") ?? "Loading communication methods...");
        update();
        try {
            const instances = await requestJson("/api/v1/communication-instances");
            if (request !== sequence) return;
            const selected = new Set(center?.communicationInstanceIds || []);
            const available = new Set();
            configurations = instances.map(entry => entry.configuration);
            for (const entry of instances) {
                const c = entry.configuration;
                available.add(c.id);
                const label = document.createElement("label");
                label.className = "center-communication-option";
                const checkbox = document.createElement("input");
                checkbox.type = "checkbox";
                checkbox.dataset.instanceId = c.id;
                checkbox.checked = selected.has(c.id);
                label.append(checkbox, document.createTextNode(`${c.label} (${globalThis.aprswcI18n?.label(c.state) ?? c.state})`));
                $("#center-communication-options").append(label);
            }
            const missing = [...selected].some(id => !available.has(id));
            ready = !missing;
            $("#center-communication-message").textContent = missing
                ? (globalThis.aprswcI18n?.mark("a-selected-method-was-deleted-refresh-methods-an.794447db") ?? "A selected method was deleted. Refresh methods and review the selection before saving.")
                : instances.length ? "" : (globalThis.aprswcI18n?.mark("no-communication-methods-configured.77cdfc55") ?? "No communication methods configured.");
            $("#save-center").disabled = !ready;
            update();
        } catch (error) {
            if (request !== sequence) return;
            $("#center-communication-message").textContent = (globalThis.aprswcI18n?.mark("communication-methods-could-not-be-loaded-refres.d8622255") ?? "Communication methods could not be loaded. Refresh methods to try again.");
        }
    }
    async function refresh() {
        try {
            const center = editingCenterId ? await requestJson(`/api/v1/welcome-centers/${editingCenterId}`) : null;
            await load(center);
        } catch (error) {
            ready = false;
            $("#save-center").disabled = true;
            $("#center-communication-message").textContent = (globalThis.aprswcI18n?.mark("this-welcome-center-could-not-be-refreshed-close.1a41b08e") ?? "This Welcome Center could not be refreshed. Close and reopen the editor.");
        }
    }
    $("#center-communication-mode").addEventListener("change", update);
    $("#center-communication-options").addEventListener("change", update);
    $('#center-form input[name="callsign"]').addEventListener("input", update);
    $("#refresh-center-communications").addEventListener("click", refresh);
    return { load, refresh, isReady: () => ready, value: () => ({
        communicationMode: $("#center-communication-mode").value,
        routingVersion: version,
        communicationInstanceIds: $("#center-communication-mode").value === "ALL" ? []
            : [...$("#center-communication-options").querySelectorAll("input:checked")].map(input => input.dataset.instanceId)
    }) };
})();
