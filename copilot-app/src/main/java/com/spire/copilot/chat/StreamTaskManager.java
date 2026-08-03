package com.spire.copilot.chat;

import com.spire.copilot.llm.DefaultStreamCancellationHandle;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * In-process registry of running chat streams. Single-user, single-process:
 * no Redis broadcast needed.
 */
@Component
public class StreamTaskManager {

    private final Map<String, DefaultStreamCancellationHandle> tasks = new ConcurrentHashMap<>();

    public DefaultStreamCancellationHandle register(String taskId) {
        DefaultStreamCancellationHandle handle = new DefaultStreamCancellationHandle();
        tasks.put(taskId, handle);
        return handle;
    }

    public boolean cancel(String taskId) {
        DefaultStreamCancellationHandle handle = tasks.get(taskId);
        if (handle == null) {
            return false;
        }
        handle.cancel();
        return true;
    }

    public boolean isCancelled(String taskId) {
        DefaultStreamCancellationHandle handle = tasks.get(taskId);
        return handle == null || handle.isCancelled();
    }

    public void unregister(String taskId) {
        tasks.remove(taskId);
    }
}
