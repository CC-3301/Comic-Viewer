package com.cc3301.comicviewer.core.source

/**
 * 用例里「打开就是这本书」的取句柄捷径：绝大多数用例只关心页与字节，
 * 三种结果（Opened / EmptyBook / NotABook）各自的分岔另有专门的用例钉住。
 */
internal suspend fun openedBook(source: Source, id: String): BookHandle =
    when (val result = source.openBook(id)) {
        is BookOpenResult.Opened -> result.handle
        is BookOpenResult.EmptyBook -> result.handle
        BookOpenResult.NotABook -> throw AssertionError("应为书：$id")
    }

/** 同上，打开并定好落点（不是一本书的分岔另有专门用例） */
internal suspend fun openedLanding(source: Source, id: String, alwaysFirstPage: Boolean): BookOpening =
    when (val landing = openBookAtLanding(source, id, alwaysFirstPage)) {
        is BookLanding.Opened -> landing.opening
        BookLanding.NotABook -> throw AssertionError("应为书：$id")
    }
