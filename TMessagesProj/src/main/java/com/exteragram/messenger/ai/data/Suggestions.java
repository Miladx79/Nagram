package com.exteragram.messenger.ai.data;

import org.telegram.messenger.R;

/**
 * Built-in roles. The first argument is the stable id (saved as the selected role, so it never
 * changes); the name and prompt shown and sent are localized string resources, and every prompt
 * asks the model to answer in the user's language. The first three keep Nagram XF's custom emoji,
 * the others use Telegram's animated version of their standard emoji.
 */
public enum Suggestions {
    ASSISTANT("Assistant", R.string.AIRoleAssistant, R.string.AIRoleAssistantPrompt, "🤖", 5372981976804366741L),
    SUMMARIZER("Summarizer", R.string.AIRoleSummarizer, R.string.AIRoleSummarizerPrompt, "🔎", 5188311512791393083L),
    BULLETS("Bullet summary", R.string.AIRoleBullets, R.string.AIRoleBulletsPrompt, "📋", 0),
    ACTION_ITEMS("Action items", R.string.AIRoleTasks, R.string.AIRoleTasksPrompt, "📌", 0),
    PROOFREADER("Proofreader", R.string.AIRoleProofreader, R.string.AIRoleProofreaderPrompt, "📝", 5334882760735598374L),
    GRAMMAR("Grammar fixer", R.string.AIRoleGrammar, R.string.AIRoleGrammarPrompt, "✅", 0),
    FORMAL("Formal rewriter", R.string.AIRoleFormal, R.string.AIRoleFormalPrompt, "👔", 0),
    FRIENDLY("Friendly rewriter", R.string.AIRoleFriendly, R.string.AIRoleFriendlyPrompt, "😊", 0),
    SHORTEN("Shorten", R.string.AIRoleShorten, R.string.AIRoleShortenPrompt, "✂️", 0),
    EXPAND("Expand", R.string.AIRoleExpand, R.string.AIRoleExpandPrompt, "📖", 0),
    TRANSLATOR("Translator", R.string.AIRoleTranslator, R.string.AIRoleTranslatorPrompt, "🌐", 0),
    PERSIAN_ENGLISH("Persian-English translator", R.string.AIRoleFaEn, R.string.AIRoleFaEnPrompt, "🔄", 0),
    REPLY_IDEAS("Reply ideas", R.string.AIRoleReplies, R.string.AIRoleRepliesPrompt, "💬", 0),
    EMAIL("Email writer", R.string.AIRoleEmail, R.string.AIRoleEmailPrompt, "📧", 0),
    SOCIAL_POST("Social post writer", R.string.AIRoleSocial, R.string.AIRoleSocialPrompt, "📣", 0),
    EXPLAIN("Explain simply", R.string.AIRoleExplain, R.string.AIRoleExplainPrompt, "💡", 0),
    TUTOR("Study tutor", R.string.AIRoleTutor, R.string.AIRoleTutorPrompt, "🎓", 0),
    CODE("Code helper", R.string.AIRoleCode, R.string.AIRoleCodePrompt, "💻", 0),
    FACT_CHECKER("Fact checker", R.string.AIRoleFactCheck, R.string.AIRoleFactCheckPrompt, "🧐", 0),
    TONE("Tone analyzer", R.string.AIRoleTone, R.string.AIRoleTonePrompt, "🌡️", 0),
    DEBATE("Devil's advocate", R.string.AIRoleDebate, R.string.AIRoleDebatePrompt, "⚖️", 0),
    POET("Poet", R.string.AIRolePoet, R.string.AIRolePoetPrompt, "🪶", 0),
    PERSIAN_LITERARY("Persian literary style", R.string.AIRolePersianLiterary, R.string.AIRolePersianLiteraryPrompt, "📜", 0),
    FUN("Joker", R.string.AIRoleFun, R.string.AIRoleFunPrompt, "😂", 0);

    private final Role role;

    Suggestions(String id, int nameRes, int promptRes, String emoji, long emojiId) {
        this.role = new Role(id, "").setEmojiId(emojiId).setSuggestion(true).setLocalized(nameRes, promptRes, emoji);
    }

    public Role getRole() {
        return role;
    }
}
