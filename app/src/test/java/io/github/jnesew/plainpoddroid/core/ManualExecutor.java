package io.github.jnesew.plainpoddroid.core;

import java.util.ArrayDeque;
import java.util.concurrent.Executor;

/** Single-threaded test queue. Use separate instances for workers and callbacks. */
public final class ManualExecutor implements Executor {
    private final ArrayDeque<Runnable> tasks = new ArrayDeque<>();
    @Override public void execute(Runnable task) { tasks.add(task); }
    public void runNext() { tasks.remove().run(); }
    public void runAll() { while (!isEmpty()) runNext(); }
    public boolean isEmpty() { return tasks.isEmpty(); }
    public int size() { return tasks.size(); }
}
