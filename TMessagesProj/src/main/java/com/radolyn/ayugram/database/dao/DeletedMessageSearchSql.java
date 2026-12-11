package com.radolyn.ayugram.database.dao;

/** test24: SQL pieces shared by the paged deleted-message search queries and their COUNT twins. */
final class DeletedMessageSearchSql {
    /** Same rule as AyuHistoryHook.hasContent: text, a saved file or a serialized document. */
    static final String CONTENT = "((text IS NOT NULL AND text != '') OR (mediaPath IS NOT NULL AND mediaPath != '') OR documentSerialized IS NOT NULL)";
    /** Text match, query escaped by AyuMessagesController.escapeSearchQuery. */
    static final String TEXT = "text IS NOT NULL AND text != '' AND text LIKE '%' || :query || '%' ESCAPE '\\'";

    private DeletedMessageSearchSql() {
    }
}
