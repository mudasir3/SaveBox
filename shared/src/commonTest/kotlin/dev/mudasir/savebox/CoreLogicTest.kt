package dev.mudasir.savebox

import dev.mudasir.savebox.capture.LinkMetadataFetcher
import dev.mudasir.savebox.capture.detectSource
import dev.mudasir.savebox.capture.extractFirstUrl
import dev.mudasir.savebox.capture.stripUrl
import dev.mudasir.savebox.model.Save
import dev.mudasir.savebox.model.SaveIntent
import dev.mudasir.savebox.model.SaveStatus
import dev.mudasir.savebox.model.SaveType
import dev.mudasir.savebox.model.SourceApp
import dev.mudasir.savebox.tagging.RuleBasedTagger
import dev.mudasir.savebox.ui.LibraryFilter
import dev.mudasir.savebox.ui.SortOrder
import dev.mudasir.savebox.ui.StatusGroup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinksTest {
    @Test
    fun extractsFirstUrlAndTrimsPunctuation() {
        assertEquals(
            "https://www.instagram.com/reel/abc123/",
            extractFirstUrl("Look at this https://www.instagram.com/reel/abc123/. so good"),
        )
        assertNull(extractFirstUrl("no links here"))
    }

    @Test
    fun stripsUrlFromSharedText() {
        val url = "https://vm.tiktok.com/ZM123/"
        assertEquals("Best karahi in Lahore", stripUrl("Best karahi in Lahore $url", url))
        assertNull(stripUrl(url, url))
    }

    @Test
    fun detectsSourcesFromHosts() {
        assertEquals(SourceApp.INSTAGRAM, detectSource("https://www.instagram.com/p/xyz"))
        assertEquals(SourceApp.TIKTOK, detectSource("https://vm.tiktok.com/ZM123/"))
        assertEquals(SourceApp.FACEBOOK, detectSource("https://fb.watch/abc"))
        assertEquals(SourceApp.FACEBOOK, detectSource("https://m.facebook.com/story.php?id=1"))
        assertEquals(SourceApp.LINKEDIN, detectSource("https://www.linkedin.com/posts/someone_activity-1"))
        assertEquals(SourceApp.LINKEDIN, detectSource("https://lnkd.in/abc"))
        assertEquals(SourceApp.YOUTUBE, detectSource("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals(SourceApp.X, detectSource("https://x.com/user/status/1"))
        assertEquals(SourceApp.WEB, detectSource("https://developer.android.com/kotlin"))
        assertEquals(SourceApp.NOTE, detectSource(null))
    }
}

class TaggerTest {
    private val tagger = RuleBasedTagger()

    @Test
    fun recipeFromTikTokIsSomethingToTry() {
        val r = tagger.classify("Easy chicken karahi recipe 🔥 ingredients: 2 tbsp oil #food #desi", null, SourceApp.TIKTOK)
        assertEquals(SaveType.RECIPE, r.type)
        assertEquals(SaveIntent.TRY, r.intent)
        assertTrue("food" in r.tags)
        assertTrue("desi" in r.tags)
    }

    @Test
    fun linkedInHiringPostIsAJobToApplyFor() {
        val r = tagger.classify("We're hiring a Senior Android Engineer (Kotlin, Compose). Remote. Apply now!", null, SourceApp.LINKEDIN)
        assertEquals(SaveType.JOB, r.type)
        assertEquals(SaveIntent.APPLY, r.intent)
        assertTrue("kotlin" in r.tags)
        assertTrue("android" in r.tags)
    }

    @Test
    fun videoTutorialIsToWatch() {
        val r = tagger.classify("How to structure a KMP project — step by step tutorial", null, SourceApp.YOUTUBE)
        assertEquals(SaveType.TUTORIAL, r.type)
        assertEquals(SaveIntent.WATCH, r.intent)
    }

    @Test
    fun placeIsToVisit() {
        val r = tagger.classify("Hidden gem cafe in Gulberg 📍 must visit this weekend", null, SourceApp.INSTAGRAM)
        assertEquals(SaveType.PLACE, r.type)
        assertEquals(SaveIntent.VISIT, r.intent)
    }

    @Test
    fun unknownVideoDefaultsToWatch() {
        val r = tagger.classify("", "https://www.instagram.com/reel/x", SourceApp.INSTAGRAM)
        assertEquals(SaveType.OTHER, r.type)
        assertEquals(SaveIntent.WATCH, r.intent)
    }
}

class OpenGraphTest {
    @Test
    fun parsesOpenGraphTagsInAnyAttributeOrder() {
        val html = """
            <html><head>
            <title>Fallback title</title>
            <meta property="og:title" content="Senior Android role &amp; more">
            <meta content="https://cdn.example.com/a.jpg" property="og:image" />
            <meta name="description" content="A &quot;great&quot; post">
            <meta property="og:site_name" content="LinkedIn">
            </head></html>
        """.trimIndent()
        val meta = LinkMetadataFetcher.parseOpenGraph(html)!!
        assertEquals("Senior Android role & more", meta.title)
        assertEquals("https://cdn.example.com/a.jpg", meta.imageUrl)
        assertEquals("A \"great\" post", meta.description)
        assertEquals("LinkedIn", meta.author)
    }

    @Test
    fun fallsBackToTitleTagAndDecodesNumericEntities() {
        val meta = LinkMetadataFetcher.parseOpenGraph("<title>Caf&#233; &#x1F354; guide</title>")!!
        assertEquals("Café 🍔 guide", meta.title)
    }

    @Test
    fun returnsNullWhenNothingUseful() {
        assertNull(LinkMetadataFetcher.parseOpenGraph("<html><body>login required</body></html>"))
    }
}

class LibraryFilterTest {
    private fun save(
        id: Long,
        source: SourceApp = SourceApp.INSTAGRAM,
        type: SaveType = SaveType.OTHER,
        intent: SaveIntent = SaveIntent.WATCH,
        status: SaveStatus = SaveStatus.NEW,
        body: String = "",
        tags: List<String> = emptyList(),
        createdAt: Long = id,
    ) = Save(
        id = id, sourceApp = source, url = null, title = null, body = body, author = null, thumbnailUrl = null,
        thumbnailPath = null, localImagePath = null, ocrText = null, note = null, type = type, intent = intent, status = status,
        keepForever = false, userEdited = false, remindAt = null, createdAt = createdAt, updatedAt = createdAt,
        lastTouchedAt = createdAt, tags = tags,
    )

    private val saves = listOf(
        save(1, SourceApp.TIKTOK, SaveType.RECIPE, SaveIntent.TRY, body = "Chicken karahi", tags = listOf("food")),
        save(2, SourceApp.LINKEDIN, SaveType.JOB, SaveIntent.APPLY, body = "Android role at fintech"),
        save(3, SourceApp.TIKTOK, SaveType.RECIPE, SaveIntent.TRY, SaveStatus.DONE, body = "Brownies"),
        save(4, SourceApp.SCREENSHOT, SaveType.TUTORIAL, SaveIntent.READ, SaveStatus.ARCHIVED, body = "Kotlin flows cheat sheet"),
    )

    @Test
    fun defaultShowsOnlyOpenSavesNewestFirst() {
        assertEquals(listOf(2L, 1L), LibraryFilter().apply(saves).map { it.id })
    }

    @Test
    fun combinesSourceTypeAndStatus() {
        val f = LibraryFilter(status = StatusGroup.ALL, sources = setOf(SourceApp.TIKTOK), types = setOf(SaveType.RECIPE))
        assertEquals(listOf(3L, 1L), f.apply(saves).map { it.id })
    }

    @Test
    fun searchMatchesAllTermsCaseInsensitive() {
        val f = LibraryFilter(status = StatusGroup.ALL, query = "kotlin CHEAT")
        assertEquals(listOf(4L), f.apply(saves).map { it.id })
    }

    @Test
    fun tagAndSortFilters() {
        assertEquals(listOf(1L), LibraryFilter(tag = "food").apply(saves).map { it.id })
        assertEquals(listOf(1L, 2L), LibraryFilter(sort = SortOrder.OLDEST).apply(saves).map { it.id })
    }
}

class VideoPreviewTest {
    @Test
    fun youtubeIdsFromEveryUrlShape() {
        val id = "dQw4w9WgXcQ"
        listOf(
            "https://youtu.be/$id",
            "https://www.youtube.com/watch?v=$id&t=42",
            "https://m.youtube.com/watch?feature=share&v=$id",
            "https://youtube.com/shorts/$id?si=abc",
            "https://www.youtube.com/live/$id",
        ).forEach { assertEquals(id, dev.mudasir.savebox.capture.youtubeVideoId(it), it) }
        assertEquals("https://i.ytimg.com/vi/$id/hqdefault.jpg", dev.mudasir.savebox.capture.youtubeThumbnailUrl("https://youtu.be/$id"))
        assertNull(dev.mudasir.savebox.capture.youtubeVideoId("https://www.youtube.com/@channel"))
    }

    @Test
    fun instagramShortcodes() {
        assertEquals("C1a2B3c4", dev.mudasir.savebox.capture.instagramShortcode("https://www.instagram.com/reel/C1a2B3c4/?igsh=xyz"))
        assertEquals("Cxyz_-1", dev.mudasir.savebox.capture.instagramShortcode("https://instagram.com/p/Cxyz_-1/"))
        assertEquals("ABC", dev.mudasir.savebox.capture.instagramShortcode("https://www.instagram.com/someuser/reel/ABC/"))
        assertNull(dev.mudasir.savebox.capture.instagramShortcode("https://www.instagram.com/someuser/"))
    }

    @Test
    fun instagramEmbedImageIsFound() {
        val html = """<div><img class="Avatar" src="https://x/avatar.jpg">
            <img alt="post" class="EmbeddedMediaImage" src="https://scontent.cdninstagram.com/v/t51/abc.jpg?a=1&amp;b=2"></div>"""
        assertEquals(
            "https://scontent.cdninstagram.com/v/t51/abc.jpg?a=1&b=2",
            LinkMetadataFetcher.parseInstagramEmbedImage(html),
        )
        assertNull(LinkMetadataFetcher.parseInstagramEmbedImage("<img class=\"Avatar\" src=\"a.jpg\">"))
    }

    @Test
    fun previewPrefersLocalFiles() {
        val base = Save(
            id = 1, sourceApp = SourceApp.TIKTOK, url = null, title = null, body = null, author = null,
            thumbnailUrl = "https://cdn/x.jpg", thumbnailPath = null, localImagePath = null, ocrText = null, note = null,
            type = SaveType.OTHER, intent = SaveIntent.WATCH, status = SaveStatus.NEW, keepForever = false,
            userEdited = false, remindAt = null, createdAt = 0, updatedAt = 0, lastTouchedAt = 0, tags = emptyList(),
        )
        assertEquals("https://cdn/x.jpg", base.previewImage)
        assertEquals("file:///data/t.jpg", base.copy(thumbnailPath = "/data/t.jpg").previewImage)
        assertEquals("file:///data/mine.png", base.copy(thumbnailPath = "/data/t.jpg", localImagePath = "/data/mine.png").previewImage)
        assertTrue(base.isVideo)
        assertTrue(base.copy(sourceApp = SourceApp.GALLERY, tags = listOf(Save.VIDEO_TAG)).isVideo)
    }
}
