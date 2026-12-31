package fi.jommi.rivi

import android.app.Instrumentation
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import java.io.File

/** Detached native Views only. No Activity, network, user preferences, media or remote injection. */
internal object SplitChecks {
    fun run(runner: Instrumentation, test: (String, () -> Unit) -> Unit) {
        val base = runner.targetContext
        check(base.packageName == "dev.zane.pretttv.stability")
        for ((width, font) in listOf(1920 to 1f, 1280 to 1.5f)) {
            test("Split $width queue, actions, artwork, shortcut routing, empty history and trim") {
                var error: Throwable? = null
                runner.runOnMainSync {
                    try {
                        val context = base.createConfigurationContext(Configuration(base.resources.configuration).apply { fontScale = font })
                        val loader = ArtworkLoader(context)
                        val scale = width/1920f
                        var played: Program? = null
                        var saved: Program? = null
                        var options: Program? = null
                        val stage = AfterHoursStage(context, scale, loader, { _, _ -> "" }, { played = it },
                            { p, _ -> options = p }, {}, {}, {}, {}, { _, _ -> }, { _, _ -> },
                            panorama = false, endInset = 0, split = true, isSaved = { saved == it },
                            toggle = { saved = it }, save = { true })
                        val feature = stage.feature
                        val controls = checkNotNull(stage.controls)
                        val nav = View(context).apply { id = View.generateViewId() }
                        val apps = List(8) { View(context).apply { id = View.generateViewId() } }
                        controls.watch.id = View.generateViewId()
                        stage.connect(nav, apps)
                        val list = listOf("Northern Lights", "The Long Journey", "Harbor", "A Very Long Title Beyond the Edge of the Screen", "Last Stop").mapIndexed { i, name ->
                            Program("$i", name, "S2 E4", "", "test.stream", "Service", "test:play",
                                position = 120_000L * (i+1), duration = 1_500_000, watchingSource = true, engagedAt = 100L-i)
                        }
                        fun layout(items: List<Program>, pins: DeskPins = DeskPins()) {
                            stage.bind(HomeContent(watching = items.reversed()), emptyList(), emptyList(), setOf("test.stream"),
                                false, pins, null, false)
                            val w = (1768 * scale).toInt()
                            val h = (761 * scale).toInt()
                            stage.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                            stage.layout(0, 0, w, h)
                        }
                        try {
                            layout(list)
                            val rows = controls.rows
                            check(rows.all { it.right < feature.left && it.visibility == View.VISIBLE })
                            check(rows.zipWithNext().all { (a,b) -> a.bottom < b.top })
                            check(feature.nextFocusLeftId == rows.first().id)
                            check(feature.nextFocusRightId == controls.watch.id)
                            check(rows.last().nextFocusDownId == stage.pins.first().id)
                            check(apps.last().nextFocusUpId == stage.pins.last().id)
                            check(controls.watch.right < feature.right && controls.watch.bottom < feature.bottom)
                            stage.rememberApp(apps.first())
                            check(stage.pins.first().nextFocusDownId == apps.first().id)
                            layout(list.map { it.copy(position = it.position + 1) })
                            check(stage.pins.first().nextFocusDownId == apps.first().id)
                            layout(list)
                            feature.performClick()
                            check(played == list.first())
                            for ((i,row) in rows.withIndex()) {
                                row.performClick()
                                row.performLongClick()
                                check(played == list[i+1] && options == played)
                                check(row.contentDescription.contains(list[i+1].title))
                            }
                            controls.watch.performClick()
                            check(saved == list.first())
                            layout(list)
                            check(controls.watch.contentDescription.startsWith("Remove"))
                            val sample = Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888)
                            sample.eraseColor(Color.rgb(48,75,105))
                            val shot = Bitmap.createBitmap(stage.width, stage.height, Bitmap.Config.ARGB_8888)
                            try {
                                for (tile in rows + feature + stage.pins) tile.setArtwork(sample)
                                stage.draw(Canvas(shot))
                                val row = rows.first()
                                check(shot.getPixel(row.left + row.height/2,row.top + row.height/2) == sample.getPixel(0,0))
                                check(shot.getPixel(feature.left+feature.width/2,feature.top+feature.height/5) == sample.getPixel(0,0))
                                // The shortcut glyph must survive the switch from Panorama to Split.
                                val strip = stage.pins.first().parent as View
                                val cy = strip.top + strip.height / 2
                                check((cy-10..cy+10).any { y -> (20..60).any { x ->
                                    Color.red(shot.getPixel((x*scale).toInt(), y)) > 150
                                } })
                                File(base.filesDir,"split-$width.png").outputStream().use {
                                    check(shot.compress(Bitmap.CompressFormat.PNG,100,it))
                                }
                                stage.trim(true)
                                shot.eraseColor(Color.TRANSPARENT)
                                stage.draw(Canvas(shot))
                                check(shot.getPixel(row.left + row.height/2,row.top + row.height/2) != sample.getPixel(0,0))
                            } finally { shot.recycle(); sample.recycle() }
                            layout(list.take(2), DeskPins(expanded = true))
                            check(rows.count { it.visibility == View.VISIBLE } == 1)
                            check(rows.first().nextFocusDownId == apps.first().id && stage.pins.all { it.visibility == View.GONE })
                            check(controls.watch.bottom < feature.bottom && controls.watch.top > feature.height/2)
                            layout(emptyList())
                            check(rows.none { it.visibility == View.VISIBLE } && controls.watch.visibility == View.GONE)
                            check(feature.nextFocusLeftId == feature.id && feature.nextFocusRightId == feature.id)
                            check(stage.pins.none { it.visibility == View.GONE })
                        } finally { stage.discard(); loader.close() }
                    } catch (failure: Throwable) { error = failure }
                }
                error?.let { throw it }
            }
        }
    }
}
