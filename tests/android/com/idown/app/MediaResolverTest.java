package com.idown.app;

import java.util.ArrayList;

public class MediaResolverTest {
    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean cond, String detail) {
        if (cond) {
            passed++;
            System.out.println("PASS: " + name);
        } else {
            failed++;
            System.out.println("FAIL: " + name + " -> " + detail);
        }
    }

    private static void assertThrows(String name, Runnable r) {
        try {
            r.run();
            failed++;
            System.out.println("FAIL: " + name + " -> expected exception");
        } catch (RuntimeException e) {
            passed++;
            System.out.println("PASS: " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        // 1. URL normalization & kind detection
        MediaResolver.ParsedLink reel = MediaResolver.parseLink("Watch this! https://www.instagram.com/reel/Cop84x6u7CP/?igsh=abc123 thanks");
        check("normalize reel with shared text", "https://www.instagram.com/reel/Cop84x6u7CP/".equals(reel.canonicalUrl), reel.canonicalUrl);
        check("detect reel kind", MediaResolver.KIND_REEL.equals(reel.kind), reel.kind);
        check("extract reel shortcode", "Cop84x6u7CP".equals(reel.shortcode), reel.shortcode);

        MediaResolver.ParsedLink reels = MediaResolver.parseLink("https://instagram.com/reels/XYZ_123/");
        check("normalize /reels/ plural", "https://www.instagram.com/reels/XYZ_123/".equals(reels.canonicalUrl) && MediaResolver.KIND_REEL.equals(reels.kind), reels.canonicalUrl);

        MediaResolver.ParsedLink post = MediaResolver.parseLink("https://www.instagram.com/p/CUbHfhpswxt/?utm_source=ig");
        check("detect post kind", MediaResolver.KIND_POST.equals(post.kind) && "CUbHfhpswxt".equals(post.shortcode), post.kind);

        MediaResolver.ParsedLink story = MediaResolver.parseLink("https://www.instagram.com/stories/nasa/1234567890/");
        check("detect story kind", MediaResolver.KIND_STORY.equals(story.kind), story.kind);

        MediaResolver.ParsedLink profile = MediaResolver.parseLink("https://www.instagram.com/instagram/");
        check("detect profile kind", MediaResolver.KIND_PROFILE.equals(profile.kind) && "instagram".equals(profile.username), profile.kind);

        assertThrows("reject non-https", () -> {
            try { MediaResolver.parseLink("http://www.instagram.com/reel/Abc/"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        assertThrows("reject explore page", () -> {
            try { MediaResolver.parseLink("https://www.instagram.com/explore/"); }
            catch (Exception e) { throw new RuntimeException(e); }
        });

        // 2. Host allowlist
        check("allow cdninstagram", MediaResolver.mediaHost("https://scontent-ccu2-1.cdninstagram.com/o1/v/t2/video.mp4?sig=1"), "cdninstagram");
        check("allow fbcdn", MediaResolver.mediaHost("https://video.fbcdn.net/v/video.mp4"), "fbcdn");
        check("reject evil host", !MediaResolver.mediaHost("https://evil.cdninstagram.com.attacker.test/v.mp4"), "evil");
        check("reject http media", !MediaResolver.mediaHost("http://scontent.cdninstagram.com/v.mp4"), "http");
        check("reject userinfo media", !MediaResolver.mediaHost("https://user:pass@scontent.cdninstagram.com/v.mp4"), "userinfo");

        // 3. Embed double-encoded contextJSON for GraphVideo (Reel)
        String reelEmbedJson = "{\"context\":{\"type\":\"GraphVideo\",\"shortcode\":\"Cop84x6u7CP\"},"
            + "\"gql_data\":{\"shortcode_media\":{\"__typename\":\"GraphVideo\",\"shortcode\":\"Cop84x6u7CP\","
            + "\"is_video\":true,\"video_duration\":18.9,\"video_url\":\"https://scontent-ccu2-1.cdninstagram.com/o1/v/reel.mp4?a=1&b=2\","
            + "\"thumbnail_src\":\"https://scontent-ccu1-2.cdninstagram.com/v/thumb.jpg\","
            + "\"display_url\":\"https://scontent-ccu1-2.cdninstagram.com/v/display.jpg\","
            + "\"dimensions\":{\"width\":1080,\"height\":1920},"
            + "\"owner\":{\"username\":\"creator_one\",\"profile_pic_url\":\"https://scontent.cdninstagram.com/v/avatar.jpg\"},"
            + "\"edge_media_to_caption\":{\"edges\":[{\"node\":{\"text\":\"Test reel caption\"}}]}}}}";
        String reelEmbedHtml = "<script>window.__additionalDataLoaded('x', {\"contextJSON\":\""
            + escapeForJsString(reelEmbedJson) + "\"});</script>";

        MediaResolver.Result reelResult = MediaResolver.parseEmbed(reelEmbedHtml, MediaResolver.KIND_REEL);
        check("reel embed extracts 1 video item", reelResult.items.size() == 1 && reelResult.items.get(0).video, "count=" + reelResult.items.size());
        check("reel embed keeps mp4 url with decoded query", reelResult.items.size() == 1 && reelResult.items.get(0).url.contains("reel.mp4?a=1&b=2"), reelResult.items.isEmpty() ? "empty" : reelResult.items.get(0).url);
        check("reel embed sets thumbnail", reelResult.items.size() == 1 && reelResult.items.get(0).thumbnailUrl != null && reelResult.items.get(0).thumbnailUrl.contains("thumb.jpg"), "thumb");
        check("reel embed sets owner & duration", "creator_one".equals(reelResult.ownerUsername) && Math.abs(reelResult.durationSeconds - 18.9) < 0.01, reelResult.ownerUsername + " / " + reelResult.durationSeconds);
        check("reel embed is NOT thumbnailOnly", !reelResult.thumbnailOnly, "thumbnailOnly");

        // 4. Embed double-encoded contextJSON for GraphSidecar (Carousel)
        String sidecarJson = "{\"gql_data\":{\"shortcode_media\":{\"__typename\":\"GraphSidecar\","
            + "\"owner\":{\"username\":\"everydayastronaut\"},"
            + "\"edge_sidecar_to_children\":{\"edges\":["
            + "{\"node\":{\"__typename\":\"GraphImage\",\"is_video\":false,\"display_url\":\"https://scontent.cdninstagram.com/v/p1.jpg\"}},"
            + "{\"node\":{\"__typename\":\"GraphVideo\",\"is_video\":true,\"video_url\":\"https://scontent.cdninstagram.com/v/p2.mp4\",\"display_url\":\"https://scontent.cdninstagram.com/v/p2_thumb.jpg\"}},"
            + "{\"node\":{\"__typename\":\"GraphImage\",\"is_video\":false,\"display_url\":\"https://scontent.cdninstagram.com/v/p3.jpg\"}}"
            + "]}}}}";
        String sidecarHtml = "<script>\"contextJSON\":\"" + escapeForJsString(sidecarJson) + "\"</script>";
        MediaResolver.Result sidecarResult = MediaResolver.parseEmbed(sidecarHtml, MediaResolver.KIND_POST);
        check("sidecar extracts all 3 slides", sidecarResult.items.size() == 3, "count=" + sidecarResult.items.size());
        check("sidecar slide types jpg/mp4/jpg", sidecarResult.items.size() == 3 && !sidecarResult.items.get(0).video && sidecarResult.items.get(1).video && !sidecarResult.items.get(2).video, "types");

        // 5. Fallback page with only og:image on a REEL must mark thumbnailOnly=true
        String thumbOnlyHtml = "<html><head><meta property=\"og:image\" content=\"https://scontent.cdninstagram.com/v/cover.jpg?a=1&amp;b=2\" /></head></html>";
        MediaResolver.Result thumbResult = MediaResolver.parsePage(thumbOnlyHtml, MediaResolver.KIND_REEL);
        check("reel fallback flags thumbnailOnly", thumbResult.thumbnailOnly && thumbResult.items.size() == 1 && !thumbResult.items.get(0).video, "thumbOnly=" + thumbResult.thumbnailOnly);

        // 6. Profile prefers HD avatar
        String profileHtml = "<script type=\"application/json\">{\"profile_pic_url\":\"https://scontent.cdninstagram.com/v/low.jpg\",\"profile_pic_url_hd\":\"https://scontent.cdninstagram.com/v/hd.jpg\",\"username\":\"nasa\"}</script>";
        MediaResolver.Result profileResult = MediaResolver.parsePage(profileHtml, MediaResolver.KIND_PROFILE);
        check("profile prefers hd url", profileResult.items.size() == 1 && profileResult.items.get(0).url.contains("hd.jpg"), profileResult.items.isEmpty() ? "empty" : profileResult.items.get(0).url);

        System.out.println("SUMMARY: passed=" + passed + " failed=" + failed);
        if (failed > 0) System.exit(1);
    }

    private static String escapeForJsString(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("/", "\\/");
    }
}
