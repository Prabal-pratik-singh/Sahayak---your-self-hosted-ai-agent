package com.sahayak.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * General web search — the piece that lets the agent answer "anything
 * current" instead of only Wikipedia-shaped questions.
 *
 * Two engines, same hybrid pattern as image generation:
 * 1. Brave Search API when the owner sets a key (free tier, robust JSON).
 * 2. DuckDuckGo's HTML endpoint as the keyless default — works with zero
 *    setup, at the cost of being a scrape that could need upkeep someday.
 */
@Service
public class WebSearchService {

    private static final int MAX_RESULTS = 5;
    private static final Pattern DDG_RESULT = Pattern.compile(
            "class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern DDG_SNIPPET = Pattern.compile(
            "class=\"result__snippet\"[^>]*>(.*?)</a>", Pattern.DOTALL);

    private final RestClient http;
    private final ObjectMapper mapper;
    private final String braveKey;
    private final String tavilyKey;

    public WebSearchService(RestClient.Builder restClientBuilder,
                            ObjectMapper mapper,
                            @Value("${app.search.brave-key:}") String braveKey,
                            @Value("${app.search.tavily-key:}") String tavilyKey) {
        this.http = restClientBuilder
                .defaultHeader(HttpHeaders.USER_AGENT,
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0")
                .build();
        this.mapper = mapper;
        this.braveKey = braveKey;
        this.tavilyKey = tavilyKey;
    }

    /** Top results as "1. Title\n   URL\n   snippet" lines, or an ERROR string. */
    public String search(String query) {
        try {
            if (!braveKey.isBlank()) {
                return brave(query);
            }
            if (!tavilyKey.isBlank()) {
                return tavily(query);
            }
            return duckDuckGo(query);
        } catch (Exception e) {
            return "ERROR: web search failed: " + e.getMessage();
        }
    }

    /** Tavily (tavily.com): free 1000 searches/month, email-only signup — the recommended engine. */
    private String tavily(String query) throws Exception {
        JsonNode response = mapper.readTree(http.post()
                .uri(URI.create("https://api.tavily.com/search"))
                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                .body(mapper.writeValueAsString(java.util.Map.of(
                        "api_key", tavilyKey,
                        "query", query,
                        "max_results", MAX_RESULTS)))
                .retrieve().body(String.class));
        StringBuilder out = new StringBuilder("Web results for '" + query + "':\n");
        int n = 0;
        for (JsonNode r : response.path("results")) {
            if (++n > MAX_RESULTS) break;
            out.append(n).append(". ").append(r.path("title").asText("(no title)"))
                    .append("\n   ").append(r.path("url").asText(""))
                    .append("\n   ").append(shorten(r.path("content").asText("")))
                    .append('\n');
        }
        String answer = response.path("answer").asText("");
        if (!answer.isBlank()) {
            out.insert(0, "Suggested answer: " + answer + "\n\n");
        }
        return n == 0 ? "No web results for '" + query + "'." : out.toString().strip();
    }

    private static String shorten(String text) {
        return text.length() <= 300 ? text : text.substring(0, 300) + "…";
    }

    private String brave(String query) throws Exception {
        JsonNode results = mapper.readTree(http.get()
                        .uri(URI.create("https://api.search.brave.com/res/v1/web/search?count=" + MAX_RESULTS
                                + "&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8)))
                        .header("X-Subscription-Token", braveKey)
                        .header(HttpHeaders.ACCEPT, "application/json")
                        .retrieve().body(String.class))
                .path("web").path("results");
        StringBuilder out = new StringBuilder("Web results for '" + query + "':\n");
        int n = 0;
        for (JsonNode r : results) {
            if (++n > MAX_RESULTS) break;
            out.append(n).append(". ").append(r.path("title").asText("(no title)"))
                    .append("\n   ").append(r.path("url").asText(""))
                    .append("\n   ").append(WebTools.htmlToText(r.path("description").asText("")))
                    .append('\n');
        }
        return n == 0 ? "No web results for '" + query + "'." : out.toString().strip();
    }

    private String duckDuckGo(String query) {
        String html = http.get()
                .uri(URI.create("https://html.duckduckgo.com/html/?q="
                        + URLEncoder.encode(query, StandardCharsets.UTF_8)))
                .retrieve().body(String.class);
        if (html == null || html.isBlank()) {
            return "ERROR: the search engine returned nothing — try again.";
        }
        // DDG bot-challenge page (common on residential/datacenter IPs): be
        // honest and point at the zero-cost fix instead of pretending.
        if (html.contains("<title>Captcha") || html.contains("anomaly-modal")
                || html.contains("challenge-form")) {
            return "ERROR: keyless web search is blocked on this network (bot check). "
                    + "The server owner can enable reliable search in 2 minutes with a free "
                    + "Tavily key (tavily.com, email-only signup) set as TAVILY_API_KEY.";
        }
        Matcher links = DDG_RESULT.matcher(html);
        Matcher snippets = DDG_SNIPPET.matcher(html);
        StringBuilder out = new StringBuilder("Web results for '" + query + "':\n");
        int n = 0;
        while (links.find() && n < MAX_RESULTS) {
            n++;
            out.append(n).append(". ").append(WebTools.htmlToText(links.group(2)))
                    .append("\n   ").append(realUrl(links.group(1)));
            if (snippets.find()) {
                out.append("\n   ").append(WebTools.htmlToText(snippets.group(1)));
            }
            out.append('\n');
        }
        return n == 0
                ? "No web results for '" + query + "' (the search engine may be rate-limiting — try again shortly)."
                : out.toString().strip();
    }

    /** DuckDuckGo wraps result links in a redirect: //duckduckgo.com/l/?uddg=<real-url>. */
    static String realUrl(String href) {
        int at = href.indexOf("uddg=");
        if (at < 0) {
            return href;
        }
        String encoded = href.substring(at + 5);
        int amp = encoded.indexOf('&');
        if (amp >= 0) {
            encoded = encoded.substring(0, amp);
        }
        return URLDecoder.decode(encoded, StandardCharsets.UTF_8);
    }
}
