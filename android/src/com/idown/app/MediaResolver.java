package com.idown.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MediaResolver {
    static final String KIND_REEL = "reel";
    static final String KIND_POST = "post";
    static final String KIND_STORY = "story";
    static final String KIND_PROFILE = "profile";

    static final class ParsedLink {
        final String canonicalUrl;
        final String kind;
        final String shortcode;
        final String username;

        ParsedLink(String canonicalUrl, String kind, String shortcode, String username) {
            this.canonicalUrl = canonicalUrl;
            this.kind = kind;
            this.shortcode = shortcode;
            this.username = username;
        }
    }

    static final class Item {
        final String url;
        final String thumbnailUrl;
        final boolean video;
        final int width;
        final int height;

        Item(String url, String thumbnailUrl, boolean video, int width, int height) {
            this.url = url;
            this.thumbnailUrl = thumbnailUrl;
            this.video = video;
            this.width = width;
            this.height = height;
        }
    }

    static final class ProfileInfo {
        final String fullName;
        final String followers;
        final String following;
        final String postsCount;
        final String bio;
        final ArrayList<Item> stories;

        ProfileInfo(String fullName, String followers, String following, String postsCount,
                    String bio, ArrayList<Item> stories) {
            this.fullName = fullName;
            this.followers = followers;
            this.following = following;
            this.postsCount = postsCount;
            this.bio = bio;
            this.stories = stories == null ? new ArrayList<>() : stories;
        }
    }

    static final class Result {
        final String kind;
        final String sourceUrl;
        final String shortcode;
        final String ownerUsername;
        final String caption;
        final double durationSeconds;
        final boolean thumbnailOnly;
        final String source;
        final ArrayList<Item> items;
        final ProfileInfo profile;

        Result(String kind, String sourceUrl, String shortcode, String ownerUsername,
               String caption, double durationSeconds, boolean thumbnailOnly,
               String source, ArrayList<Item> items) {
            this(kind, sourceUrl, shortcode, ownerUsername, caption, durationSeconds, thumbnailOnly, source, items, null);
        }

        Result(String kind, String sourceUrl, String shortcode, String ownerUsername,
               String caption, double durationSeconds, boolean thumbnailOnly,
               String source, ArrayList<Item> items, ProfileInfo profile) {
            this.kind = kind;
            this.sourceUrl = sourceUrl;
            this.shortcode = shortcode;
            this.ownerUsername = ownerUsername;
            this.caption = caption;
            this.durationSeconds = durationSeconds;
            this.thumbnailOnly = thumbnailOnly;
            this.source = source;
            this.items = items;
            this.profile = profile;
        }
    }

    private static final String USER_AGENT = "instantz/2.5 (personal media viewer)";
    private static final Pattern SHARED_URL = Pattern.compile("https://(?:www\\.)?instagram\\.com/[^\\s<>\"']+", Pattern.CASE_INSENSITIVE);
    private static final Pattern MEDIA_PATH = Pattern.compile("^/(p|reel|reels|tv)/([A-Za-z0-9_-]+)/?$");
    private static final Pattern STORY_PATH = Pattern.compile("^/stories/([A-Za-z0-9_.]+)/([0-9]+)/?$");
    private static final Pattern PROFILE_PATH = Pattern.compile("^/([A-Za-z0-9_.]{1,30})/?$");
    private static final Pattern CONTEXT_JSON = Pattern.compile("\"contextJSON\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern SCRIPT = Pattern.compile("<script\\b([^>]*)>(.*?)</script\\s*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern META = Pattern.compile("<meta\\b([^>]*)>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ATTR = Pattern.compile("([\\w:-]+)\\s*=\\s*([\"'])(.*?)\\2", Pattern.DOTALL);
    private static final Pattern RESERVED = Pattern.compile("^(?:accounts|explore|stories|direct|reels|reel|p|tv|share|legal|about|developer|privacy)$", Pattern.CASE_INSENSITIVE);

    static ParsedLink parseLink(String text) throws Exception {
        if (text == null || text.trim().isEmpty()) {
            throw new Exception("Paste an Instagram link first");
        }
        Matcher m = SHARED_URL.matcher(text.trim());
        if (!m.find()) {
            throw new Exception("Use an HTTPS instagram.com link");
        }
        String raw = m.group().replaceAll("[.,!;)\\]]+$", "");
        URI uri = new URI(raw);
        String path = uri.getPath();
        if (path == null || path.isEmpty()) {
            throw new Exception("Use a reel, post, story or profile link");
        }
        Matcher media = MEDIA_PATH.matcher(path);
        if (media.matches()) {
            String seg = media.group(1).toLowerCase(Locale.ROOT);
            String code = media.group(2);
            String kind = seg.equals("p") ? KIND_POST : KIND_REEL;
            return new ParsedLink("https://www.instagram.com/" + seg + "/" + code + "/", kind, code, null);
        }
        Matcher story = STORY_PATH.matcher(path);
        if (story.matches()) {
            String user = story.group(1);
            String id = story.group(2);
            return new ParsedLink("https://www.instagram.com/stories/" + user + "/" + id + "/", KIND_STORY, id, user);
        }
        Matcher profile = PROFILE_PATH.matcher(path);
        if (profile.matches()) {
            String user = profile.group(1);
            if (RESERVED.matcher(user).matches()) {
                throw new Exception("Use a specific reel, post, story or profile link");
            }
            return new ParsedLink("https://www.instagram.com/" + user + "/", KIND_PROFILE, null, user);
        }
        if (path.startsWith("/share/")) {
            throw new Exception("Open this share link in Instagram and copy the direct reel or post URL");
        }
        throw new Exception("Use a reel, post, story or profile link");
    }

    static boolean mediaHost(String value) {
        try {
            URI uri = new URI(value);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)) {
                return false;
            }
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("cdninstagram.com") || host.endsWith(".cdninstagram.com")
                    || host.equals("fbcdn.net") || host.endsWith(".fbcdn.net");
        } catch (Exception e) {
            return false;
        }
    }

    private static final Pattern PROFILE_COUNTS = Pattern.compile("([0-9][0-9.,]*[KMBkmb]?)\\s+Followers?,?\\s+([0-9][0-9.,]*[KMBkmb]?)\\s+Following,?\\s+([0-9][0-9.,]*[KMBkmb]?)\\s+Posts?", Pattern.CASE_INSENSITIVE);
    private static final Pattern BIO_QUOTE = Pattern.compile("on Instagram:\\s*\"(.*)\"\\s*$", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_ENTITY = Pattern.compile("&#(x?[0-9A-Fa-f]+);");

    private static String decodeEntities(String input) {
        if (input == null) return null;
        String s = input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#039;", "'")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ");
        Matcher m = HTML_ENTITY.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            try {
                String code = m.group(1);
                int cp = code.startsWith("x") || code.startsWith("X")
                    ? Integer.parseInt(code.substring(1), 16)
                    : Integer.parseInt(code);
                m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (Exception ignored) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        return sb.toString().trim();
    }

    static ProfileInfo parseProfileMeta(String ogTitle, String ogDescription, String metaDescription) {
        String fullName = null;
        if (ogTitle != null) {
            String t = decodeEntities(ogTitle);
            int paren = t.indexOf(" (@");
            if (paren > 0) fullName = t.substring(0, paren).trim();
        }
        String followers = null;
        String following = null;
        String postsCount = null;
        String statsSource = ogDescription != null ? decodeEntities(ogDescription)
            : (metaDescription != null ? decodeEntities(metaDescription) : null);
        if (statsSource != null) {
            Matcher cm = PROFILE_COUNTS.matcher(statsSource);
            if (cm.find()) {
                followers = cm.group(1);
                following = cm.group(2);
                postsCount = cm.group(3);
            }
        }
        String bio = null;
        if (metaDescription != null) {
            String decoded = decodeEntities(metaDescription);
            Matcher bm = BIO_QUOTE.matcher(decoded);
            if (bm.find()) {
                String candidate = bm.group(1).trim();
                if (!candidate.isEmpty()) bio = candidate;
            }
        }
        return new ProfileInfo(fullName, followers, following, postsCount, bio, new ArrayList<>());
    }

    static Result resolve(String input) throws Exception {
        ParsedLink link = parseLink(input);
        if (KIND_POST.equals(link.kind) || KIND_REEL.equals(link.kind)) {
            Result embedResult = tryResolveEmbed(link);
            if (embedResult != null && !embedResult.items.isEmpty()) {
                return embedResult;
            }
        }
        String html = fetchHtml(link.canonicalUrl);
        Result pageResult = parsePage(html, link.kind);
        return new Result(
            link.kind,
            link.canonicalUrl,
            link.shortcode,
            pageResult.ownerUsername != null ? pageResult.ownerUsername : link.username,
            pageResult.caption,
            pageResult.durationSeconds,
            pageResult.thumbnailOnly,
            "page",
            pageResult.items,
            pageResult.profile
        );
    }

    private static Result tryResolveEmbed(ParsedLink link) {
        String[] candidates = KIND_REEL.equals(link.kind)
            ? new String[]{
                "https://www.instagram.com/reel/" + link.shortcode + "/embed/captioned/",
                "https://www.instagram.com/p/" + link.shortcode + "/embed/captioned/"
            }
            : new String[]{
                "https://www.instagram.com/p/" + link.shortcode + "/embed/captioned/"
            };
        for (String embedUrl : candidates) {
            try {
                String html = fetchHtml(embedUrl);
                Result parsed = parseEmbed(html, link.kind);
                if (!parsed.items.isEmpty()) {
                    return new Result(
                        link.kind,
                        link.canonicalUrl,
                        link.shortcode,
                        parsed.ownerUsername,
                        parsed.caption,
                        parsed.durationSeconds,
                        parsed.thumbnailOnly,
                        "embed",
                        parsed.items
                    );
                }
            } catch (Exception ignored) {
                // Fall back to next embed route or standard page HTML.
            }
        }
        return null;
    }

    private static String fetchHtml(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", USER_AGENT);
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml");
        try {
            int status = conn.getResponseCode();
            if (status == 429) {
                throw new Exception("Instagram rate limit reached. Try again later");
            }
            if (status != 200) {
                throw new Exception("Instagram could not serve this link. It may be private or unavailable");
            }
            URL finalUrl = conn.getURL();
            String finalHost = finalUrl.getHost() == null ? "" : finalUrl.getHost().toLowerCase(Locale.ROOT);
            if (!(finalHost.equals("www.instagram.com") || finalHost.equals("instagram.com"))
                    || finalUrl.getPath().contains("/accounts/")) {
                throw new Exception("Instagram requires sign-in for this link");
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream in = conn.getInputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (bytes.size() + n > 8 * 1024 * 1024) {
                        throw new Exception("Page is too large to process");
                    }
                    bytes.write(buffer, 0, n);
                }
            }
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private static String cleanUrl(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "null".equals(trimmed)) return null;
        return trimmed
            .replace("&amp;", "&")
            .replace("&#x26;", "&")
            .replace("&#38;", "&")
            .replace("\\u0026", "&")
            .replace("\\/", "/");
    }

    private static String nonEmpty(JSONObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.isNull(key)) return null;
        String v = obj.optString(key, null);
        if (v == null || v.trim().isEmpty() || "null".equals(v)) return null;
        return v;
    }

    private static String pickDisplayUrl(JSONObject node) {
        String best = cleanUrl(nonEmpty(node, "display_url"));
        JSONObject dims = node.optJSONObject("dimensions");
        long maxArea = -1L;
        if (best != null && mediaHost(best) && dims != null) {
            long dw = dims.optLong("width", 0);
            long dh = dims.optLong("height", 0);
            if (dw > 0 && dh > 0) maxArea = dw * dh;
        }
        JSONArray res = node.optJSONArray("display_resources");
        if (res != null && res.length() > 0) {
            for (int i = 0; i < res.length(); i++) {
                JSONObject r = res.optJSONObject(i);
                if (r == null) continue;
                long w = r.optLong("config_width", 0);
                long h = r.optLong("config_height", 0);
                long area = w > 0 && h > 0 ? w * h : 0;
                String u = cleanUrl(nonEmpty(r, "src"));
                // Strict '>' keeps the uncropped full aspect ratio when widths tie (e.g. 540x960 vs 540x540).
                if (u != null && mediaHost(u) && area > maxArea) {
                    maxArea = area;
                    best = u;
                }
            }
        }
        return best;
    }

    private static String pickThumbnailUrl(JSONObject node) {
        // Prefer full-ratio uncropped display_url over square-cropped thumbnail_src.
        String display = pickDisplayUrl(node);
        if (display != null && mediaHost(display)) return display;
        String thumb = cleanUrl(nonEmpty(node, "thumbnail_src"));
        if (thumb != null && mediaHost(thumb)) return thumb;
        return null;
    }

    private static String pickBestCandidate(JSONArray arr) {
        if (arr == null || arr.length() == 0) return null;
        String best = null;
        long maxArea = -1L;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.optJSONObject(i);
            if (obj == null) continue;
            String u = cleanUrl(nonEmpty(obj, "url"));
            if (u == null || !mediaHost(u)) continue;
            long w = obj.optLong("width", 0);
            long h = obj.optLong("height", 0);
            long area = w > 0 && h > 0 ? w * h : 0;
            if (best == null || area > maxArea) {
                maxArea = area;
                best = u;
            }
        }
        return best;
    }

    private static String extractCaption(JSONObject sm) {
        JSONObject capObj = sm.optJSONObject("edge_media_to_caption");
        if (capObj == null) return null;
        JSONArray edges = capObj.optJSONArray("edges");
        if (edges == null || edges.length() == 0) return null;
        JSONObject first = edges.optJSONObject(0);
        JSONObject node = first == null ? null : first.optJSONObject("node");
        String text = nonEmpty(node, "text");
        if (text == null) return null;
        text = text.replace('\n', ' ').replace('\r', ' ').trim();
        return text.length() > 140 ? text.substring(0, 140).trim() + "…" : text;
    }

    static Result parseEmbed(String html, String kind) {
        ArrayList<Item> items = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        String owner = null;
        String caption = null;
        double duration = 0;
        String shortcode = null;

        Matcher m = CONTEXT_JSON.matcher(html);
        if (m.find()) {
            try {
                // Unescape outer JS string literal into raw JSON, then parse.
                String innerJson = (String) new JSONTokener("\"" + m.group(1) + "\"").nextValue();
                JSONObject root = new JSONObject(innerJson);
                JSONObject gql = root.optJSONObject("gql_data");
                JSONObject sm = gql == null ? null : gql.optJSONObject("shortcode_media");
                if (sm != null) {
                    shortcode = nonEmpty(sm, "shortcode");
                    JSONObject ownerObj = sm.optJSONObject("owner");
                    if (ownerObj != null) {
                        owner = nonEmpty(ownerObj, "username");
                    }
                    caption = extractCaption(sm);
                    duration = sm.optDouble("video_duration", 0);
                    if (Double.isNaN(duration) || duration < 0) duration = 0;

                    JSONObject sidecar = sm.optJSONObject("edge_sidecar_to_children");
                    JSONArray edges = sidecar == null ? null : sidecar.optJSONArray("edges");
                    if (edges != null && edges.length() > 0) {
                        for (int i = 0; i < edges.length() && items.size() < 50; i++) {
                            JSONObject edge = edges.optJSONObject(i);
                            JSONObject node = edge == null ? null : edge.optJSONObject("node");
                            if (node == null) continue;
                            addEmbedNode(node, items, seen);
                        }
                    } else {
                        addEmbedNode(sm, items, seen);
                    }
                }
            } catch (Exception ignored) {
                // Return empty result so caller falls back cleanly.
            }
        }
        boolean hasVideo = false;
        for (Item item : items) {
            if (item.video) {
                hasVideo = true;
                break;
            }
        }
        boolean thumbOnly = KIND_REEL.equals(kind) && !items.isEmpty() && !hasVideo;
        return new Result(kind, null, shortcode, owner, caption, duration, thumbOnly, "embed", items);
    }

    private static void addEmbedNode(JSONObject node, ArrayList<Item> out, HashSet<String> seen) {
        JSONObject dims = node.optJSONObject("dimensions");
        int w = dims == null ? 0 : dims.optInt("width", 0);
        int h = dims == null ? 0 : dims.optInt("height", 0);
        String thumb = pickThumbnailUrl(node);
        boolean isVideo = node.optBoolean("is_video", false)
                || "GraphVideo".equals(nonEmpty(node, "__typename"));
        String videoUrl = cleanUrl(nonEmpty(node, "video_url"));
        if (videoUrl != null && mediaHost(videoUrl)) {
            if (seen.add(videoUrl)) {
                out.add(new Item(videoUrl, thumb, true, w, h));
            }
            return;
        }
        if (isVideo) {
            String v = pickBestCandidate(node.optJSONArray("video_versions"));
            if (v != null && seen.add(v)) {
                out.add(new Item(v, thumb, true, w, h));
                return;
            }
        }
        String displayUrl = pickDisplayUrl(node);
        if (displayUrl != null && mediaHost(displayUrl) && seen.add(displayUrl)) {
            out.add(new Item(displayUrl, thumb != null ? thumb : displayUrl, false, w, h));
        }
    }

    private static void addSimple(ArrayList<Item> out, HashSet<String> seen, String raw, boolean video, String thumb) {
        if (out.size() >= 50) return;
        String url = cleanUrl(raw);
        if (url != null && mediaHost(url) && seen.add(url)) {
            out.add(new Item(url, thumb != null ? thumb : (video ? null : url), video, 0, 0));
        }
    }

    private static void walk(Object value, boolean profile, ArrayList<Item> out, HashSet<String> seen, int depth, String[] ownerHolder) {
        if (depth > 40 || out.size() >= 50) return;
        if (value instanceof JSONObject) {
            JSONObject obj = (JSONObject) value;
            if (ownerHolder[0] == null) {
                String u = nonEmpty(obj, "username");
                if (u != null && u.length() <= 30) ownerHolder[0] = u;
            }
            if (profile) {
                String hd = nonEmpty(obj, "profile_pic_url_hd");
                if (hd != null) addSimple(out, seen, hd, false, null);
                if (out.isEmpty()) {
                    String std = nonEmpty(obj, "profile_pic_url");
                    if (std != null) addSimple(out, seen, std, false, null);
                }
                if (!out.isEmpty()) return;
            } else {
                String video = nonEmpty(obj, "video_url");
                if (video == null) video = nonEmpty(obj, "contentUrl");
                if (video != null) addSimple(out, seen, video, true, cleanUrl(nonEmpty(obj, "thumbnail_src")));
                String bestVideo = pickBestCandidate(obj.optJSONArray("video_versions"));
                if (bestVideo != null) {
                    addSimple(out, seen, bestVideo, true, null);
                }
                JSONObject versions = obj.optJSONObject("image_versions2");
                JSONArray candidates = versions == null ? null : versions.optJSONArray("candidates");
                if (video == null && bestVideo == null && !obj.optBoolean("is_video")) {
                    String bestImg = pickBestCandidate(candidates);
                    if (bestImg != null) addSimple(out, seen, bestImg, false, null);
                }
            }
            for (Iterator<String> it = obj.keys(); it.hasNext();) {
                if (profile && !out.isEmpty()) return;
                walk(obj.opt(it.next()), profile, out, seen, depth + 1, ownerHolder);
            }
        } else if (value instanceof JSONArray) {
            JSONArray arr = (JSONArray) value;
            for (int i = 0; i < arr.length(); i++) {
                if (profile && !out.isEmpty()) return;
                walk(arr.opt(i), profile, out, seen, depth + 1, ownerHolder);
            }
        }
    }

    static Result parsePage(String page, String kind) {
        boolean profile = KIND_PROFILE.equals(kind);
        ArrayList<Item> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        String[] ownerHolder = new String[1];
        Matcher scripts = SCRIPT.matcher(page);
        while (scripts.find()) {
            String attrs = scripts.group(1).toLowerCase(Locale.ROOT);
            if (!attrs.contains("application/json") && !attrs.contains("application/ld+json")) continue;
            try {
                walk(new JSONTokener(scripts.group(2)).nextValue(), profile, out, seen, 0, ownerHolder);
            } catch (Exception ignored) {
            }
            if (profile && !out.isEmpty()) break;
        }
        String ogImage = null;
        String ogVideo = null;
        String ogTitle = null;
        String ogDescription = null;
        String metaDescription = null;
        Matcher metas = META.matcher(page);
        while (metas.find()) {
            String key = null;
            String content = null;
            Matcher attrs = ATTR.matcher(metas.group(1));
            while (attrs.find()) {
                String name = attrs.group(1).toLowerCase(Locale.ROOT);
                if (name.equals("property") || name.equals("name")) key = attrs.group(3);
                if (name.equals("content")) content = attrs.group(3);
            }
            if ("og:image".equals(key)) ogImage = content;
            if ("og:video".equals(key) || "og:video:secure_url".equals(key)) ogVideo = content;
            if ("og:title".equals(key)) ogTitle = content;
            if ("og:description".equals(key)) ogDescription = content;
            if ("description".equals(key)) metaDescription = content;
        }
        if (out.isEmpty()) {
            if (!profile && ogVideo != null) {
                addSimple(out, seen, ogVideo, true, cleanUrl(ogImage));
            }
            if (out.isEmpty() && ogImage != null) {
                addSimple(out, seen, ogImage, false, null);
            }
        }
        boolean hasVideo = false;
        for (Item item : out) {
            if (item.video) {
                hasVideo = true;
                break;
            }
        }
        boolean thumbOnly = KIND_REEL.equals(kind) && !out.isEmpty() && !hasVideo;
        String caption = decodeEntities(ogTitle);
        if (caption != null && caption.length() > 140) caption = caption.substring(0, 140).trim() + "…";
        ProfileInfo profileInfo = profile ? parseProfileMeta(ogTitle, ogDescription, metaDescription) : null;
        return new Result(kind, null, null, ownerHolder[0], caption, 0, thumbOnly, "page", out, profileInfo);
    }
}
