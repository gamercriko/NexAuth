package com.nexauth;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

import java.util.regex.Pattern;

/** Keeps "issued server command: /login <password>" lines out of the console and log files. */
public final class LogFilter extends AbstractFilter {

    private static final Pattern SENSITIVE = Pattern.compile(
            "issued server command: /(?:nexauth:)?(?:login|l|register|reg)(?:\\s|$)",
            Pattern.CASE_INSENSITIVE);

    private volatile boolean active = true;

    @Override
    public Result filter(LogEvent event) {
        if (!active || event == null) return Result.NEUTRAL;
        Message message = event.getMessage();
        if (message == null) return Result.NEUTRAL;
        String text = message.getFormattedMessage();
        if (text != null && SENSITIVE.matcher(text).find()) return Result.DENY;
        return Result.NEUTRAL;
    }

    public void disable() {
        active = false;
    }

    public static LogFilter install(NexAuth plugin) {
        try {
            LogFilter filter = new LogFilter();
            filter.start();
            ((Logger) LogManager.getRootLogger()).addFilter(filter);
            return filter;
        } catch (Throwable t) {
            plugin.getLogger().warning("Could not install the password log filter: " + t.getMessage());
            return null;
        }
    }
}
