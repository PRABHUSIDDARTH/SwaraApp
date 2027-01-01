package com.psthetech.swara.ui.selection;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.ToLongFunction;

/** Which rows are ticked, tracked by key so it survives list reloads. */
public final class SelectionModel<T> {
    private final ToLongFunction<T> key;
    private final Set<Long> keys = new HashSet<>();

    public SelectionModel(ToLongFunction<T> key) {
        this.key = key;
    }

    public void toggle(T item) {
        long k = key.applyAsLong(item);
        if (!keys.remove(k)) keys.add(k);
    }

    public boolean contains(T item) {
        return keys.contains(key.applyAsLong(item));
    }

    public int size() {
        return keys.size();
    }

    public void selectAll(List<T> items) {
        for (T item : items) keys.add(key.applyAsLong(item));
    }

    public void retain(List<T> items) {
        Set<Long> present = new HashSet<>();
        for (T item : items) present.add(key.applyAsLong(item));
        keys.retainAll(present);
    }

    public void clear() {
        keys.clear();
    }

    /** The ticked items, in the order the list shows them. */
    public List<T> selected(List<T> items) {
        List<T> out = new ArrayList<>();
        for (T item : items) {
            if (contains(item)) out.add(item);
        }
        return out;
    }
}
