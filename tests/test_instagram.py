import unittest
from unittest.mock import patch

import instagram


class PreviewTest(unittest.TestCase):
    @patch('instagram.download')
    def test_caption(self, download):
        download.return_value = b"""<meta content="42 likes - author: &quot;Tea &amp; coffee! More.&quot;" property="og:description">
        <meta property="og:image" content="https://cdninstagram.com.example.org/test.jpg">"""
        self.assertEqual(instagram.preview('reel/Ab_c-'), {'title':'Tea & coffee!', 'image':''})
        download.assert_called_once_with('www.instagram.com','/reel/Ab_c-/',1500000)

    def test_fallback(self):
        self.assertEqual(instagram.title({'og:description':'user on December 4, 2026',
                                          'og:title':'Reel by user'}), 'Reel by user')
        self.assertEqual(instagram.title({'og:title':'Login • Instagram'}), '')

    def test_paths(self):
        for key in ['https://example.org','p/../test','reel/abc?query','p/abc/']:
            with self.assertRaises(ValueError):
                instagram.preview(key)
