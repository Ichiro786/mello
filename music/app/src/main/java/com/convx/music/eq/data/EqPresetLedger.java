/*
 * Mello • Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.eq.data;

import com.convx.music.di.MusicStoreLease;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Short-lived transaction state. No static presets or output-device history. */
final class EqPresetLedger<T> {
    @FunctionalInterface
    interface Identifier<T> { String id(T row); }

    private final MusicStoreLease lease;
    private final Identifier<T> identify;
    private final LinkedHashMap<String,T> rows = new LinkedHashMap<>();
    // A missing key means "keep current". A present key with null means explicit EQ off.
    private final LinkedHashMap<String,String> outputs;
    private String activeId;

    EqPresetLedger(MusicStoreLease lease, List<T> presets, String active,
                   Map<String,String> devices, Identifier<T> identify) {
        this.lease = lease;
        this.identify = identify;
        lease.requireCurrent();
        for (T preset : presets) {
            if (rows.put(key(preset), preset) != null) throw invalid();
        }
        if (active != null && !rows.containsKey(active)) throw invalid();
        activeId = active;
        outputs = new LinkedHashMap<>(devices);
        for (Map.Entry<String,String> e : outputs.entrySet()) {
            if (e.getKey() == null || (e.getValue() != null && !rows.containsKey(e.getValue()))) {
                throw invalid();
            }
        }
        lease.requireCurrent();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid Music EQ preset state");
    }

    private String key(T preset) {
        if (preset == null) throw invalid();
        String id = identify.id(preset);
        if (id == null || id.isEmpty()) throw invalid();
        return id;
    }

    void save(T preset) {
        lease.requireCurrent();
        rows.put(key(preset), preset);
    }

    void delete(String id) {
        lease.requireCurrent();
        if (id == null || rows.remove(id) == null) return;
        if (id.equals(activeId)) activeId = null;
        for (Map.Entry<String,String> e : outputs.entrySet()) {
            if (id.equals(e.getValue())) e.setValue(null);
        }
    }

    void activate(String id, String output) {
        lease.requireCurrent();
        if (id != null && !rows.containsKey(id)) return;
        activeId = id;
        if (output != null) outputs.put(output, id);
    }

    void saveAndActivate(T preset, String output) {
        lease.requireCurrent();
        if (preset != null) save(preset);
        activate(preset == null ? null : key(preset), output);
    }

    void restoreOutput(String output) {
        lease.requireCurrent();
        if (outputs.containsKey(output)) activeId = outputs.get(output);
    }

    List<T> getProfiles() {
        lease.requireCurrent();
        return Collections.unmodifiableList(new ArrayList<>(rows.values()));
    }

    Map<String,String> getOutputs() {
        lease.requireCurrent();
        return Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
    }

    String getActiveId() {
        lease.requireCurrent();
        return activeId;
    }

    T getActive() {
        lease.requireCurrent();
        return rows.get(activeId);
    }
}
