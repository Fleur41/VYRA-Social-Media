package com.vyra.core.database

import androidx.paging.PagingSource
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * One row per post, shared by every list that shows it, so a like appears everywhere at once.
 * What the app changes itself has columns; the rest is the server's JSON in [payload].
 */
@Entity(tableName = "posts")
data class PostEntity(
    @PrimaryKey val id: String,
    val payload: String,
    val liked: Boolean,
    val likeCount: Int,
    val saved: Boolean,
    val commentCount: Int,
    /** Empty for posts cached before this column existed, until they load again. */
    @ColumnInfo(defaultValue = "") val authorId: String,
    @ColumnInfo(defaultValue = "0") val reposted: Boolean = false,
    @ColumnInfo(defaultValue = "0") val repostCount: Int = 0,
)

/** A post's place in a list, such as Home or one person's posts. */
@Entity(tableName = "post_lists", primaryKeys = ["list", "postId"], indices = [Index("list", "position"), Index("postId")])
data class PostListEntry(val list: String, val postId: String, val position: Int)

/** Where the next page of a list starts; `null` at the end. */
@Entity(tableName = "post_list_state")
data class PostListState(@PrimaryKey val list: String, val next: String?)

@Dao
abstract class PostDao {
    @Query(
        """SELECT posts.* FROM posts JOIN post_lists ON post_lists.postId = posts.id
           WHERE post_lists.list = :list ORDER BY post_lists.position""",
    )
    abstract fun page(list: String): PagingSource<Int, PostEntity>

    @Query("SELECT * FROM posts WHERE id = :id")
    abstract fun observe(id: String): Flow<PostEntity?>

    @Query("SELECT * FROM posts WHERE id = :id")
    abstract suspend fun get(id: String): PostEntity?

    @Query("SELECT * FROM post_list_state WHERE list = :list")
    abstract suspend fun state(list: String): PostListState?

    /** Adds a page. A post that moved between two pages keeps its first place. */
    @Transaction
    open suspend fun savePage(list: String, posts: List<PostEntity>, next: String?, replace: Boolean) {
        if (replace) deleteEntries(list)
        val start = (lastPosition(list) ?: -1) + 1
        upsert(posts)
        insertEntries(posts.mapIndexed { index, post -> PostListEntry(list, post.id, start + index) })
        saveState(PostListState(list, next))
        if (replace) deleteUnlisted()
    }

    /** Puts a new post first in [lists]. */
    @Transaction
    open suspend fun prepend(post: PostEntity, lists: List<String>) {
        upsert(listOf(post))
        insertEntries(lists.map { PostListEntry(it, post.id, (firstPosition(it) ?: 0) - 1) })
    }

    /** Puts a post that's already cached first in [list]. */
    @Transaction
    open suspend fun putFirst(id: String, list: String) {
        if (get(id) == null) return
        takeOut(id, list)
        insertEntries(listOf(PostListEntry(list, id, (firstPosition(list) ?: 0) - 1)))
    }

    @Transaction
    open suspend fun clearList(list: String) {
        deleteEntries(list)
        deleteState(list)
        deleteUnlisted()
    }

    @Transaction
    open suspend fun delete(id: String) {
        deleteEntriesOf(id)
        deletePost(id)
    }

    /** Someone was blocked: their posts leave every list. */
    @Transaction
    open suspend fun deleteByAuthor(authorId: String) {
        deleteEntriesByAuthor(authorId)
        deletePostsByAuthor(authorId)
    }

    @Transaction
    open suspend fun clearAll() {
        deleteAllEntries()
        deleteAllStates()
        deleteAllPosts()
    }

    /** Changes the like only if it isn't already that way, so a repeated tap can't count twice. */
    @Query(
        """UPDATE posts SET liked = :liked, likeCount = MAX(0, likeCount + CASE WHEN :liked THEN 1 ELSE -1 END)
           WHERE id = :id AND liked != :liked""",
    )
    abstract suspend fun setLiked(id: String, liked: Boolean)

    /** The server's count, unless the person has tapped again since. */
    @Query("UPDATE posts SET likeCount = :count WHERE id = :id AND liked = :liked")
    abstract suspend fun setLikeCount(id: String, liked: Boolean, count: Int)

    /** Changes the repost only if it isn't already that way, so a repeated tap can't count twice. */
    @Query(
        """UPDATE posts SET reposted = :reposted, repostCount = MAX(0, repostCount + CASE WHEN :reposted THEN 1 ELSE -1 END)
           WHERE id = :id AND reposted != :reposted""",
    )
    abstract suspend fun setReposted(id: String, reposted: Boolean)

    @Query("UPDATE posts SET saved = :saved WHERE id = :id")
    abstract suspend fun setSaved(id: String, saved: Boolean)

    @Query("UPDATE posts SET commentCount = MAX(0, commentCount + :change) WHERE id = :id")
    abstract suspend fun changeCommentCount(id: String, change: Int)

    @Upsert
    protected abstract suspend fun upsert(posts: List<PostEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertEntries(entries: List<PostListEntry>)

    @Upsert
    protected abstract suspend fun saveState(state: PostListState)

    @Query("SELECT MAX(position) FROM post_lists WHERE list = :list")
    protected abstract suspend fun lastPosition(list: String): Int?

    @Query("SELECT MIN(position) FROM post_lists WHERE list = :list")
    protected abstract suspend fun firstPosition(list: String): Int?

    @Query("DELETE FROM post_lists WHERE list = :list")
    protected abstract suspend fun deleteEntries(list: String)

    @Query("DELETE FROM post_list_state WHERE list = :list")
    protected abstract suspend fun deleteState(list: String)

    @Query("DELETE FROM posts WHERE id NOT IN (SELECT postId FROM post_lists)")
    protected abstract suspend fun deleteUnlisted()

    @Query("DELETE FROM post_lists WHERE postId = :id")
    protected abstract suspend fun deleteEntriesOf(id: String)

    @Query("DELETE FROM post_lists WHERE postId = :id AND list = :list")
    abstract suspend fun takeOut(id: String, list: String)

    /** Takes a post out of every other list. */
    @Query("DELETE FROM post_lists WHERE postId = :id AND list != :list")
    abstract suspend fun keepOnlyIn(id: String, list: String)

    /** Someone was muted: their posts leave the feeds and searches, but not their profile or what you saved. */
    @Query(
        """DELETE FROM post_lists WHERE postId IN (SELECT id FROM posts WHERE authorId = :authorId)
           AND (list IN ('home', 'reels') OR list LIKE 'explore:%' OR list LIKE 'search:%')""",
    )
    abstract suspend fun takeOutOfFeeds(authorId: String)

    @Query("DELETE FROM posts WHERE id = :id")
    protected abstract suspend fun deletePost(id: String)

    @Query("DELETE FROM post_lists WHERE postId IN (SELECT id FROM posts WHERE authorId = :authorId)")
    protected abstract suspend fun deleteEntriesByAuthor(authorId: String)

    @Query("DELETE FROM posts WHERE authorId = :authorId")
    protected abstract suspend fun deletePostsByAuthor(authorId: String)

    @Query("DELETE FROM post_lists")
    protected abstract suspend fun deleteAllEntries()

    @Query("DELETE FROM post_list_state")
    protected abstract suspend fun deleteAllStates()

    @Query("DELETE FROM posts")
    protected abstract suspend fun deleteAllPosts()
}
