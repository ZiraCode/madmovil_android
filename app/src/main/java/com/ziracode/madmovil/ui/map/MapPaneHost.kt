package com.ziracode.madmovil.ui.map

import com.ziracode.madmovil.domain.Board
import com.ziracode.madmovil.domain.LineInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * A screen that shows a [MapFragment] beside its own content (wide tablets).
 * The pane draws what the screen already has instead of asking the API again:
 * one board poll per stop, one line request per line.
 */
interface MapPaneHost {
    /** Stop pane: the board the stop screen keeps polling (null until the first one). */
    fun paneBoards(): Flow<Board?> = emptyFlow()

    /** Route pane: the line the line screen loaded and the direction chosen there. */
    fun paneRoute(): Flow<Pair<LineInfo, Int>?> = emptyFlow()
}
