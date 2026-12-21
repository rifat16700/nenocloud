package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class DragSelectTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun dragSelectStartsAtFirstRowWithTopContentPadding() {
        var ranges = listOf<IntRange>()
        lateinit var gridState: androidx.compose.foundation.lazy.grid.LazyGridState

        rule.setContent {
            gridState = rememberLazyGridState()
            val dragModifier = rememberDragSelect(
                gridState = gridState,
                onStart = {},
                onRange = { range -> ranges = ranges + listOf(range) },
                onEnd = {}
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 160.dp, bottom = 80.dp),
                modifier = Modifier
                    .size(width = 360.dp, height = 700.dp)
                    .then(dragModifier)
                    .testTag("grid")
            ) {
                items(30) { idx ->
                    Box(
                        modifier = Modifier
                            .height(100.dp)
                            .fillMaxSize()
                    )
                }
            }
        }

        rule.waitForIdle()
        val firstVisible = gridState.layoutInfo.visibleItemsInfo.first()
        println("DEBUG beforeContentPadding=${gridState.layoutInfo.beforeContentPadding} item0.offset=${firstVisible.offset}")

        // Press at (50px, beforeContentPadding + 20px) -> visually inside row 0!
        rule.onNodeWithTag("grid").performTouchInput {
            down(Offset(40f, 160f + 20f))
            advanceEventTime(650L)
            moveBy(Offset(120f, 220f))
            advanceEventTime(50L)
            up()
        }
        rule.waitForIdle()
        println("DEBUG ranges=$ranges")
        assertTrue("Expected drag range starting at index 0, got $ranges", ranges.any { 0 in it })
    }
}
