package com.kos.views

import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.WithAlias
import com.kos.entities.domain.withAlias

fun List<EntityRequest>.withoutAliases(): List<WithAlias<EntityRequest>> = map { it.withAlias(null) }

object ViewsTestHelper {

    val id = "1"
    val name = "name"
    val owner = "owner"
    val published = true
    val featured = false
    val basicSimpleWowView = SimpleView(id, name, listOf(owner), published, listOf(), Game.WOW, featured)
    val basicSimpleWowClassicView = SimpleView(id, name, listOf(owner), published, listOf(), Game.WOW_CLASSIC, featured)
    val basicSimpleLolView = SimpleView(id, name, listOf(owner), published, listOf(), Game.LOL, featured)
    val basicSimpleLolViews = listOf(
        basicSimpleLolView,
        basicSimpleLolView.copy(id = "2")
    )
    val basicSimpleGameViews = listOf(
        basicSimpleLolView,
        basicSimpleLolView.copy(id = "2"),
        basicSimpleWowView.copy(id = "3", featured = true)
    )
    val gigaSimpleGameViews =
        basicSimpleGameViews +
                listOf(
                    basicSimpleLolView.copy(id = "4", featured = false),
                    basicSimpleLolView.copy(id = "5", featured = true),
                    basicSimpleWowView.copy(id = "6", featured = true),
                    basicSimpleWowView.copy(id = "7", featured = false),
                    basicSimpleWowView.copy(id = "8", game = Game.WOW_CLASSIC, featured = false),
                    basicSimpleWowView.copy(id = "9", game = Game.WOW_CLASSIC, featured = true)
                )
}

fun View.toSimple() =
    SimpleView(
        this.id,
        this.name,
        this.owners,
        this.published,
        this.entities.map { it.value.id },
        this.game,
        this.featured
    )