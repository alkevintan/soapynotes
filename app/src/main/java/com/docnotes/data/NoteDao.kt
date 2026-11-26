package com.docnotes.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Query(
        """SELECT id, createdAt, title,
                  substr(CASE WHEN assessment != '' THEN assessment ELSE transcript END, 1, 160) AS preview,
                  (subjective != '' OR objective != '' OR assessment != '' OR plan != '') AS hasSoap, archived
           FROM notes WHERE archived = :archived ORDER BY createdAt DESC"""
    )
    fun observeSummaries(archived: Boolean = false): Flow<List<NoteSummary>>

    /** [pattern] is a LIKE pattern with `\` as the escape character, e.g. from [likePattern]. */
    @Query(
        """SELECT id, createdAt, title,
                  substr(CASE WHEN assessment != '' THEN assessment ELSE transcript END, 1, 160) AS preview,
                  (subjective != '' OR objective != '' OR assessment != '' OR plan != '') AS hasSoap, archived
           FROM notes
           WHERE title LIKE :pattern ESCAPE '\' OR transcript LIKE :pattern ESCAPE '\'
              OR subjective LIKE :pattern ESCAPE '\' OR objective LIKE :pattern ESCAPE '\'
              OR assessment LIKE :pattern ESCAPE '\' OR plan LIKE :pattern ESCAPE '\'
           ORDER BY createdAt DESC"""
    )
    fun search(pattern: String): Flow<List<NoteSummary>>

    @Query("SELECT * FROM notes WHERE id = :id")
    fun observe(id: Long): Flow<Note?>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): Note?

    @Insert
    suspend fun insert(note: Note): Long

    @Update
    suspend fun update(note: Note)

    @Query("UPDATE notes SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM notes WHERE id IN (:ids)")
    suspend fun getAll(ids: Collection<Long>): List<Note>

    @Insert
    suspend fun insertAll(notes: List<Note>)

    @Query("UPDATE notes SET archived = :archived WHERE id IN (:ids)")
    suspend fun setArchived(ids: Collection<Long>, archived: Boolean)

    @Query("DELETE FROM notes WHERE id IN (:ids)")
    suspend fun deleteAll(ids: Collection<Long>)
}

/** "a_b%" -> "%a\\_b\\%%": match [query] anywhere, treating % and _ literally. */
fun likePattern(query: String): String =
    "%" + query.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
