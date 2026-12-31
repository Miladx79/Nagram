package com.radolyn.ayugram.utils;

import org.telegram.tlgen.*;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.TLMethod;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.tgnet.tl.TL_stories;


public class AyuGhostUtils {

    private static final int OFFLINE_DELAY_MS = 1000;

    public static Long getDialogId(TLGen_InputPeer peer) {
        long dialogId;
        if (peer.chat_id != 0) {
            dialogId = -peer.chat_id;
        } else if (peer.channel_id != 0) {
            dialogId = -peer.channel_id;
        } else {
            dialogId = peer.user_id;
        }

        return dialogId;
    }

    public static Long getDialogId(TLGen_InputChannel peer) {
        return -peer.channel_id;
    }

    public static Long getDialogId(TLGen_InputEncryptedChat peer) {
        if (peer == null) {
            return null;
        }
        return (long) DialogObject.getEncryptedChatId(peer.chat_id);
    }

    public static ConnectionsManager getConnectionsManager() {
        return ConnectionsManager.getInstance(UserConfig.selectedAccount);
    }

    public static MessagesController getMessagesController() {
        return MessagesController.getInstance(UserConfig.selectedAccount);
    }

    public static MessagesStorage getMessagesStorage() {
        return MessagesStorage.getInstance(UserConfig.selectedAccount);
    }

    public static void markReadOnServer(int messageId, TLGen_InputPeer peer, boolean internal) {
        markReadOnServer(UserConfig.selectedAccount, messageId, peer, internal);
    }

    public static void markReadOnServer(int account, int messageId, TLGen_InputPeer peer, boolean internal) {
        TLMethod<?> req;
        if (peer instanceof TLGen_InputPeer_inputPeerChannel) {
            TLMethod_channels_readHistory request = new TLMethod_channels_readHistory();
            request.channel = MessagesController.getInputChannel(peer);
            request.max_id = messageId;
            req = request;
        } else {
            TLMethod_messages_readHistory request = new TLMethod_messages_readHistory();
            request.peer = peer;
            request.max_id = messageId;
            req = request;
        }

        AyuState.setAllowReadPacket(true, 1);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error == null) {
                if (response instanceof TLGen_messages_AffectedMessages res) {
                    MessagesController.getInstance(account).processNewDifferenceParams(-1, res.pts, -1, res.pts_count);
                }
                if (internal) FileLog.d("GhostMode: Read-after-send request completed.");
                // Go offline after sending
                if (com.radolyn.ayugram.AyuGhostConfig.forAccount(account).sendOfflinePacketAfterOnline && !internal) {
                    Utilities.globalQueue.postRunnable(() -> performStatusRequest(account, true), OFFLINE_DELAY_MS);
                }
            }
        });
    }

    public static void markReadOnServer(MessageObject message, boolean internal) {
        markReadOnServer(message, internal, null);
    }

    /**
     * @param done optional, called on the UI thread with true once the server accepted the read, false when
     *             no request could be built or the server returned an error (Ghost mode > "Read feedback").
     */
    public static void markReadOnServer(MessageObject message, boolean internal, Utilities.Callback<Boolean> done) {
        int messageId = message.getId();
        long dialogId = message.getDialogId();
        TLRPC.EncryptedChat encryptedChat = getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
        TLGen_InputPeer inputPeer = getMessagesController().getInputPeer(message.messageOwner.peer_id);
        if (done != null && encryptedChat == null && (inputPeer == null || inputPeer instanceof TLGen_InputPeer_inputPeerEmpty)) {
            AndroidUtilities.runOnUIThread(() -> done.run(false));
            return;
        }
        boolean readMessageContents = message.isVoice() || message.isRoundVideo();
        TLMethod<?> req;
        if (inputPeer instanceof TLGen_InputPeer_inputPeerChannel) {
            if (readMessageContents) {
                TLMethod_channels_readMessageContents request = new TLMethod_channels_readMessageContents();
                request.channel = MessagesController.getInputChannel(inputPeer);
                request.id.add(messageId);
                req = request;
            } else {
                TLMethod_channels_readHistory request = new TLMethod_channels_readHistory();
                request.channel = MessagesController.getInputChannel(inputPeer);
                request.max_id = messageId;
                req = request;
            }
        } else if (encryptedChat != null) {
            TLMethod_messages_readEncryptedHistory request = new TLMethod_messages_readEncryptedHistory();
            request.peer = new TLGen_InputEncryptedChat();
            request.peer.chat_id = encryptedChat.id;
            request.peer.access_hash = encryptedChat.access_hash;
            request.max_date = message.messageOwner.date != 0 ? message.messageOwner.date : getConnectionsManager().getCurrentTime();
            req = request;
        } else if (readMessageContents) {
            TLMethod_messages_readMessageContents request = new TLMethod_messages_readMessageContents();
            request.id.add(messageId);
            req = request;
        } else {
            TLMethod_messages_readHistory request = new TLMethod_messages_readHistory();
            request.peer = inputPeer;
            request.max_id = messageId;
            req = request;
        }

        AyuState.setAllowReadPacket(true, 1);
        getConnectionsManager().sendRequest(req, (response, error) -> {
            if (done != null) {
                final boolean ok = error == null;
                AndroidUtilities.runOnUIThread(() -> done.run(ok));
            }
            if (error == null) {
                if (response instanceof TLGen_messages_AffectedMessages res) {
                    getMessagesController().processNewDifferenceParams(-1, res.pts, -1, res.pts_count);
                }
                if (internal) FileLog.d("GhostMode: Read-after-send request completed.");
                // Go offline after sending
                if (com.radolyn.ayugram.AyuGhostConfig.cur().sendOfflinePacketAfterOnline && !internal) {
                    Utilities.globalQueue.postRunnable(() -> performStatusRequest(true), OFFLINE_DELAY_MS);
                }
            }
        });
    }

    public static void performStatusRequest(Boolean offline) {
        performStatusRequest(UserConfig.selectedAccount, offline);
    }

    public static void performStatusRequest(int account, Boolean offline) {
        TLMethod_account_updateStatus offlineRequest = new TLMethod_account_updateStatus();
        offlineRequest.offline = offline;

        ConnectionsManager.getInstance(account).sendRequest(offlineRequest, (response, error) -> FileLog.d("GhostMode: Status request completed."));
    }

    /** Nagram XF: before opening unread stories while ghost mode is off, offer to turn it on. */
    public static boolean maybeSuggestGhostBeforeStory(android.content.Context context, int account, long dialogId, Runnable onProceed) {
        if (!com.radolyn.ayugram.AyuGhostConfig.isSuggestGhostModeBeforeViewingStory(account)) {
            return false;
        }
        if (com.radolyn.ayugram.AyuGhostConfig.isGhostModeActive(account)) {
            return false;
        }
        long selfUserId = UserConfig.getInstance(account).getClientUserId();
        if (dialogId == selfUserId || dialogId == 0) {
            return false;
        }
        org.telegram.ui.Stories.StoriesController storiesController = MessagesController.getInstance(account).getStoriesController();
        if (storiesController == null || !storiesController.hasUnreadStories(dialogId)) {
            return false;
        }
        if (context == null) {
            return false;
        }
        org.telegram.ui.ActionBar.AlertDialog dlg = new org.telegram.ui.ActionBar.AlertDialog(context, 0);
        dlg.setTitle(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.SuggestGhostModeBeforeStoryTitle));
        dlg.setMessage(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.SuggestGhostModeBeforeStoryMessage));
        dlg.setPositiveButton(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.SuggestGhostModeBeforeStoryEnable), (d, w) -> {
            com.radolyn.ayugram.AyuGhostConfig.setGhostMode(account, true);
            if (onProceed != null) {
                onProceed.run();
            }
        });
        dlg.setNegativeButton(org.telegram.messenger.LocaleController.getString(org.telegram.messenger.R.string.SuggestGhostModeBeforeStorySkip), (d, w) -> {
            if (onProceed != null) {
                onProceed.run();
            }
        });
        dlg.show();
        return true;
    }

    public static InterceptResult interceptRequest(TLObject object, RequestDelegate onCompleteOrig) {
        return interceptRequest(UserConfig.selectedAccount, object, onCompleteOrig);
    }

    public static InterceptResult interceptRequest(int account, TLObject object, RequestDelegate onCompleteOrig) {
        com.radolyn.ayugram.AyuGhostConfig.GhostModeSettings ghost = com.radolyn.ayugram.AyuGhostConfig.forAccount(account);
        Long dialogId = extractDialogId(object);
        // 0 = no chat known: the global settings decide (per-chat overrides and chat types need a chat)
        long did = dialogId != null ? dialogId : 0L;

        // Send without sound (Never / In ghost mode / Always): in ghost mode only for the chats it covers
        if (isSilenceable(object) && AyuGhostExtras.shouldSendSilently(account, did)) {
            applySilent(object);
        }

        // "speaking" in a video chat goes out as setTyping without send_as, so it would name the real account
        boolean speaking = object instanceof TLMethod_messages_setTyping
                && ((TLMethod_messages_setTyping) object).action instanceof TLGen_SendMessageAction_speakingInGroupCallAction;
        if (speaking && dialogId != null
                && xyz.nextalone.nagram.helper.LiveGhostHelper.isSpeakingAction(account, object, dialogId)) {
            FileLog.d("GhostMode: Blocking speaking action in anonymous live.");
            return InterceptResult.Blocked(onCompleteOrig);
        }

        // Block typing if hidden; the speaking indicator is not typing, it only follows anonymous live joins (above)
        if (!speaking && (object instanceof TLMethod_messages_setTyping || object instanceof TLMethod_messages_setEncryptedTyping)
                && AyuGhostExtras.isTypingHidden(account, did)) {
            FileLog.d("GhostMode: Blocking typing status request.");
            return InterceptResult.Blocked(onCompleteOrig);
        }

        // Block read receipts if hidden (globally, or "Always hide" for this chat)
        if (isReadMessageRequest(object) && AyuGhostExtras.isReadHidden(account, did)) {
            if (!AyuState.isForcedRead(object) && !AyuState.consumeAllowReadPacket()) {
                FileLog.d("GhostMode: Blocking read status request and sending fake response.");
                sendFakeReadResponse(onCompleteOrig);
                return InterceptResult.Blocked(onCompleteOrig);
            }
        }
        // channel direct messages: reading them shows the channel that you read (no fake reply, the result is a Bool)
        if (object instanceof TLMethod_messages_readSavedHistory && AyuGhostExtras.isReadHidden(account, did)) {
            if (!AyuState.isForcedRead(object) && !AyuState.consumeAllowReadPacket()) {
                FileLog.d("GhostMode: Blocking saved history read request.");
                return InterceptResult.Blocked(onCompleteOrig);
            }
        }
        // Voice / video "played" marks (also one-time media and mention content reads)
        if (isReadContentsRequest(object) && AyuGhostExtras.isVoiceHidden(account, did)) {
            if (!AyuState.isForcedRead(object) && !AyuState.consumeAllowReadPacket()) {
                FileLog.d("GhostMode: Blocking read contents request and sending fake response.");
                sendFakeReadResponse(onCompleteOrig);
                return InterceptResult.Blocked(onCompleteOrig);
            }
        }
        // Channel post views: keep loading the counters, just don't count this view
        if (object instanceof TLMethod_messages_getMessagesViews && ((TLMethod_messages_getMessagesViews) object).increment
                && AyuGhostExtras.isPostViewHidden(account, did)) {
            FileLog.d("GhostMode: Not counting post views.");
            ((TLMethod_messages_getMessagesViews) object).increment = false;
        }
        if (isReadStoriesRequest(object) && AyuGhostExtras.isStoryHidden(account, did)) {
            FileLog.d("GhostMode: Blocking story read request.");
            return InterceptResult.Blocked(onCompleteOrig);
        }

        // Force offline if online status sending disabled
        if (object instanceof TLMethod_account_updateStatus updateStatus) {
            if (!ghost.sendOnlinePackets) {
                FileLog.d("GhostMode: Forcing offline status in updateStatus request.");
                updateStatus.offline = true;
            } else if (!updateStatus.offline && ghost.sendOfflinePacketAfterOnline) {
                // "Go offline after going online": the periodic online status goes back offline shortly after
                if (onCompleteOrig == null) {
                    AyuGhostExtras.scheduleOffline(account);
                    return InterceptResult.Proceed(null);
                }
                return InterceptResult.Proceed((response, error) -> {
                    onCompleteOrig.run(response, error);
                    if (error == null) AyuGhostExtras.scheduleOffline(account);
                });
            }
        }
        // entiny: optional ack that flips the caller's screen from "Waiting" to "Ringing", i.e. tells them this device is online
        if (!ghost.sendOnlinePackets && object instanceof org.telegram.tlgen.TLMethod_phone_receivedCall) {
            FileLog.d("GhostMode: Blocking receivedCall.");
            if (onCompleteOrig != null) {
                Utilities.stageQueue.postRunnable(() -> onCompleteOrig.run(null, null));
            }
            return InterceptResult.Blocked(onCompleteOrig);
        }

        // Handle Mark read after sending
        handleReadAfterSend(account, ghost, object);

        // Go offline after sending
        RequestDelegate effectiveOnComplete = handleOfflineAfterSend(account, ghost, object, onCompleteOrig);

        return InterceptResult.Proceed(effectiveOnComplete);
    }

    private static void handleReadAfterSend(int account, com.radolyn.ayugram.AyuGhostConfig.GhostModeSettings ghost, TLObject object) {
        if (!ghost.markReadAfterSend) {
            return;
        }
        TLGen_InputPeer peer = extractPeerForReadAfterSend(object);
        if (peer == null) {
            return;
        }
        long dialogId = AyuGhostUtils.getDialogId(peer);
        if (!AyuGhostExtras.isReadHidden(account, dialogId)) {
            return;
        }
        MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() ->
                storage.getDialogMaxMessageId(dialogId, maxId ->
                        markReadOnServer(account, maxId, peer, true)
                )
        );
    }

    private static RequestDelegate handleOfflineAfterSend(int account, com.radolyn.ayugram.AyuGhostConfig.GhostModeSettings ghost, TLObject object, RequestDelegate onCompleteOrig) {
        if ((ghost.sendOfflinePacketAfterOnline || !ghost.sendOnlinePackets) && AyuGhostExtras.isActivityRequest(object)) {
            Long dialogId = extractDialogId(object);
            if (dialogId != null && AyuGhostPreferences.getTypingOverride(dialogId) == AyuGhostPreferences.OVERRIDE_NEVER) {
                return onCompleteOrig;
            }
            if (onCompleteOrig == null) {
                // no callback to wrap (a wrapper would hide the plain Updates handling and timestamp callbacks)
                AyuGhostExtras.scheduleOffline(account);
                return null;
            }
            FileLog.d("GhostMode: Wrapping callback for offline-after-send.");

            return (response, error) -> {
                Utilities.stageQueue.postRunnable(() -> onCompleteOrig.run(response, error));
                if (error == null) {
                    FileLog.d("GhostMode: Scheduling delayed offline status update.");
                    AyuGhostExtras.scheduleOffline(account);
                }
            };
        }
        return onCompleteOrig;
    }

    private static Long extractDialogId(TLObject object) {
        if (object instanceof TLMethod_messages_setTyping obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_messages_setEncryptedTyping obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_messages_readHistory obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_messages_readEncryptedHistory obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_messages_readDiscussion obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_sendMessage obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLRPC.TL_messages_sendMedia obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_messages_sendMultiMedia obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_stories_readStories obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_stories_incrementStoryViews obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_channels_readHistory obj) {
            return getDialogId(obj.channel);
        } else if (object instanceof TLMethod_channels_readMessageContents obj) {
            return getDialogId(obj.channel);
        } else if (object instanceof TLMethod_messages_getMessagesViews obj) {
            return getDialogId(obj.peer);
        } else if (object instanceof TLMethod_messages_readSavedHistory obj) {
            if (obj.parent_peer != null) {
                long parent = getDialogId(obj.parent_peer);
                if (parent != 0) return parent;
            }
            return obj.peer != null ? getDialogId(obj.peer) : null;
        } else if (object instanceof TLMethod_messages_forwardMessages obj) {
            return obj.to_peer != null ? getDialogId(obj.to_peer) : null;
        } else if (object instanceof TLMethod_messages_sendInlineBotResult obj) {
            return obj.peer != null ? getDialogId(obj.peer) : null;
        } else if (object instanceof TLMethod_messages_sendReaction obj) {
            return obj.peer != null ? getDialogId(obj.peer) : null;
        } else if (object instanceof TLMethod_messages_sendVote obj) {
            return obj.peer != null ? getDialogId(obj.peer) : null;
        } else if (object instanceof TLMethod_messages_sendQuickReplyMessages obj) {
            return obj.peer != null ? getDialogId(obj.peer) : null;
        } else if (object instanceof TLMethod_messages_readMessageContents) {
            // private / basic group content reads carry no peer; the sender tags the chat
            return xyz.nextalone.nagram.helper.GhostExtrasHelper.getTaggedReadContentsDialog(object);
        }
        return null;
    }

    private static void sendFakeReadResponse(RequestDelegate onCompleteOrig) {
        var fakeRes = new TLGen_messages_AffectedMessages();
        fakeRes.pts = -1;
        fakeRes.pts_count = 0;
        Utilities.stageQueue.postRunnable(() -> {
            try {
                if (onCompleteOrig != null) {
                    onCompleteOrig.run(fakeRes, null);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    private static TLGen_InputPeer extractPeerFromSendObject(TLObject object) {
        if (object instanceof TLRPC.TL_messages_sendMessage) {
            return ((TLRPC.TL_messages_sendMessage) object).peer;
        } else if (object instanceof TLRPC.TL_messages_sendMedia) {
            return ((TLRPC.TL_messages_sendMedia) object).peer;
        } else if (object instanceof TLMethod_messages_sendMultiMedia) {
            return ((TLMethod_messages_sendMultiMedia) object).peer;
        }
        return null;
    }

    private static boolean isReadMessageRequest(TLObject object) {
        return object instanceof TLMethod_messages_readHistory ||
                object instanceof TLMethod_messages_readEncryptedHistory ||
                object instanceof TLMethod_messages_readDiscussion ||
                object instanceof TLMethod_channels_readHistory;
    }

    // voice / round "played", one-time media views and mention content reads (entinyGram: VOICE_READ)
    private static boolean isReadContentsRequest(TLObject object) {
        return object instanceof TLMethod_messages_readMessageContents ||
                object instanceof TLMethod_channels_readMessageContents;
    }

    // "Read on interact": sends and reactions read the chat (reactions: SendMessagesHelper.sendReaction)
    private static TLGen_InputPeer extractPeerForReadAfterSend(TLObject object) {
        if (object instanceof TLMethod_messages_forwardMessages) {
            return ((TLMethod_messages_forwardMessages) object).to_peer;
        } else if (object instanceof TLMethod_messages_sendInlineBotResult) {
            return ((TLMethod_messages_sendInlineBotResult) object).peer;
        } else if (object instanceof TLMethod_messages_sendVote) {
            return ((TLMethod_messages_sendVote) object).peer;
        }
        return extractPeerFromSendObject(object);
    }

    private static boolean isSilenceable(TLObject object) {
        return object instanceof TLRPC.TL_messages_sendMessage ||
                object instanceof TLRPC.TL_messages_sendMedia ||
                object instanceof TLMethod_messages_sendMultiMedia ||
                object instanceof TLMethod_messages_forwardMessages ||
                object instanceof TLMethod_messages_sendInlineBotResult;
    }

    private static boolean isReadStoriesRequest(TLObject object) {
        return object instanceof TLMethod_stories_readStories ||
                object instanceof TLMethod_stories_incrementStoryViews;
    }

    private static void applySilent(TLObject object) {
        if (object instanceof TLRPC.TL_messages_sendMessage obj) {
            obj.silent = true;
        } else if (object instanceof TLRPC.TL_messages_sendMedia obj) {
            obj.silent = true;
        } else if (object instanceof TLMethod_messages_sendMultiMedia obj) {
            obj.silent = true;
        } else if (object instanceof TLMethod_messages_forwardMessages obj) {
            obj.silent = true;
        } else if (object instanceof TLMethod_messages_sendInlineBotResult obj) {
            obj.silent = true;
        }
    }

    public static final class InterceptResult {
        private final boolean blockRequest;
        private final RequestDelegate effectiveOnComplete;

        private InterceptResult(boolean blockRequest, RequestDelegate effectiveOnComplete) {
            this.blockRequest = blockRequest;
            this.effectiveOnComplete = effectiveOnComplete;
        }

        public boolean blockRequest() {
            return blockRequest;
        }

        public RequestDelegate effectiveOnComplete() {
            return effectiveOnComplete;
        }

        public static InterceptResult Blocked(RequestDelegate originalOnComplete) {
            return new InterceptResult(true, originalOnComplete);
        }

        public static InterceptResult Proceed(RequestDelegate effectiveOnComplete) {
            return new InterceptResult(false, effectiveOnComplete);
        }
    }
}
