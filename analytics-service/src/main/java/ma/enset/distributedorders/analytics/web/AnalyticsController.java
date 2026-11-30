package ma.enset.distributedorders.analytics.web;

import ma.enset.distributedorders.analytics.model.OrderWindowRow;
import ma.enset.distributedorders.analytics.streams.ClosedWindowRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Feeds the dashboard. Reads the in-process view rather than the state store: with one key and a
 * 5-second window the store holds a handful of rows, and an interactive query would need a
 * partition-to-instance lookup that buys nothing here.
 */
@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final ClosedWindowRegistry registry;
    private final long windowSeconds;
    private final String outputTopic;

    public AnalyticsController(ClosedWindowRegistry registry,
                               @Value("${app.window-seconds:5}") long windowSeconds,
                               @Value("${app.output-topic:analytics-orders-window}") String outputTopic) {
        this.registry = registry;
        this.windowSeconds = windowSeconds;
        this.outputTopic = outputTopic;
    }

    @GetMapping("/windows")
    public List<OrderWindowRow> windows(@RequestParam(defaultValue = "60") int limit) {
        List<OrderWindowRow> all = registry.recent();
        return all.size() <= limit ? all : all.subList(all.size() - limit, all.size());
    }

    /** The window still accumulating, plus the closed ones behind it, in one call. */
    @GetMapping("/stream")
    public Map<String, Object> stream(@RequestParam(defaultValue = "30") int limit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("windowSeconds", windowSeconds);
        body.put("current", registry.current());
        body.put("closed", windows(limit));
        return body;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        Map<String, Object> body = new LinkedHashMap<>(registry.totals());
        body.put("windowSeconds", windowSeconds);
        body.put("outputTopic", outputTopic);
        return body;
    }
}
