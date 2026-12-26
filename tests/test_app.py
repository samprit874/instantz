import json
import unittest
from app import extract_media, media_host, normalize_url


class UrlTests(unittest.TestCase):
    def test_supported_links(self):
        cases = [
            ('https://instagram.com/reel/Ab_c-1/?igsh=abc', 'reel'),
            ('https://www.instagram.com/p/Ab123/', 'post'),
            ('https://www.instagram.com/stories/example/123/', 'story'),
            ('https://instagram.com/example.name/', 'profile'),
        ]
        for url, kind in cases:
            with self.subTest(url=url):
                clean, actual = normalize_url(url)
                self.assertEqual(actual, kind)
                self.assertNotIn('?', clean)

    def test_invalid_links(self):
        for url in ('http://instagram.com/p/abc/', 'https://example.com/p/abc/',
                    'https://instagram.com/accounts/', 'https://instagram.com/p/'):
            with self.subTest(url=url), self.assertRaises(ValueError):
                normalize_url(url)

    def test_media_hosts(self):
        self.assertTrue(media_host('https://scontent.cdninstagram.com/photo.jpg'))
        self.assertFalse(media_host('https://cdninstagram.com.example.org/photo.jpg'))


class MetadataTests(unittest.TestCase):
    def test_carousel(self):
        data = {'carousel_media': [
            {'image_versions2': {'candidates': [{'url': 'https://s.cdninstagram.com/a.jpg'}]}},
            {'video_versions': [{'url': 'https://s.cdninstagram.com/b.mp4'}],
             'image_versions2': {'candidates': [{'url': 'https://s.cdninstagram.com/b.jpg'}]}}
        ]}
        page = '<script type="application/json">' + json.dumps(data) + '</script>'
        self.assertEqual([x['type'] for x in extract_media(page, 'post')], ['image', 'video'])

    def test_open_graph_video(self):
        page = '<meta property="og:video" content="https://s.cdninstagram.com/a.mp4">'
        self.assertEqual(extract_media(page, 'reel')[0]['type'], 'video')

    def test_profile(self):
        page = '<script type="application/json">{"profile_pic_url_hd":"https://s.fbcdn.net/a.jpg"}</script>'
        self.assertEqual(extract_media(page, 'profile')[0]['type'], 'image')

    def test_empty_page(self):
        self.assertEqual(extract_media('<html>Sign in</html>', 'story'), [])


if __name__ == '__main__':
    unittest.main()
