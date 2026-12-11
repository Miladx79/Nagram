package tw.nekomimi.nekogram.helpers;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.FingerprintController;
import org.telegram.messenger.R;
import org.telegram.messenger.support.fingerprint.FingerprintManagerCompat;
import org.telegram.ui.ActionBar.ActionBarLayout;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.CallLogActivity;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.SettingsActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import tw.nekomimi.nekogram.settings.BaseNekoSettingsActivity;
import tw.nekomimi.nekogram.settings.BaseNekoXSettingsActivity;
import xyz.nextalone.nagram.NaConfig;

/**
 * Biometric lock for single sections (archive, secret chats, calls history, settings) without locking the
 * whole app. Ported from OctoGram (GPL-2.0): OctoConfig.biometricOpenArchive / biometricOpenCallsLog /
 * biometricOpenSecretChats / biometricOpenSettings, ActionBarOverride.presentFragment,
 * utils/account/FingerprintUtils.checkFingerprint and utils/account/TelegramSettingsHelper.
 * Defaults follow OctoGram: fingerprint (BIOMETRIC_STRONG) only, no device PIN, ask again after 10 seconds.
 */
public class BiometricLockHelper {

    public interface FingerprintResult {
        void onSuccess();

        default void onFailed() {
        }

        default void onError(int error) {
            onFailed();
        }
    }

    public static final int ACTION_EDIT_SETTINGS = 1;
    public static final int ACTION_OPEN_PAGE = 2;

    // OctoConfig.biometricAskEvery default (seconds)
    private static final int ASK_EVERY = 10;

    private static final ArrayList<BiometricPrompt> pendingAuths = new ArrayList<>();
    private static long lastTimeAskedFingerprint = 0;
    private static BaseFragment bypassFragment;

    // ---------- OctoGram FingerprintUtils ----------

    public static void checkFingerprint(Context context, int reason, FingerprintResult callback) {
        checkFingerprint(context, reason, false, callback);
    }

    public static void checkFingerprint(Context context, int reason, boolean ignoreLastTimeAsked, FingerprintResult callback) {
        if (Build.VERSION.SDK_INT < 23 || LaunchActivity.instance == null) {
            callback.onFailed();
            return;
        }

        if (!hasFingerprintCached()) {
            callback.onSuccess();
            return;
        }

        if (BiometricManager.from(context).canAuthenticate(getAuthenticationStatus()) != BiometricManager.BIOMETRIC_SUCCESS) {
            callback.onFailed();
            return;
        }

        if (!ignoreLastTimeAsked && (System.currentTimeMillis() - lastTimeAskedFingerprint) / 1000 < ASK_EVERY) {
            callback.onSuccess();
            return;
        }

        cancelPendingAuthentications();

        BiometricPrompt prompt = new BiometricPrompt(LaunchActivity.instance, ContextCompat.getMainExecutor(context), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationError(int errMsgId, @NonNull CharSequence errString) {
                FileLog.d("BiometricLockHelper onAuthenticationError " + errMsgId + " \"" + errString + "\"");
                callback.onError(errMsgId);
            }

            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                FileLog.d("BiometricLockHelper onAuthenticationSucceeded");
                lastTimeAskedFingerprint = System.currentTimeMillis();
                if (FingerprintController.isKeyReady() && FingerprintController.checkDeviceFingerprintsChanged()) {
                    FingerprintController.deleteInvalidKey();
                }
                callback.onSuccess();
            }

            @Override
            public void onAuthenticationFailed() {
                FileLog.d("BiometricLockHelper onAuthenticationFailed");
                callback.onFailed();
            }
        });
        BiometricPrompt.PromptInfo.Builder builder = new BiometricPrompt.PromptInfo.Builder();
        builder.setTitle(getString(reason == ACTION_EDIT_SETTINGS ? R.string.UnlockToSaveOption : R.string.UnlockToOpenPage));
        builder.setNegativeButtonText(getString(R.string.Cancel));
        builder.setAllowedAuthenticators(getAuthenticationStatus());
        pendingAuths.add(prompt);
        prompt.authenticate(builder.build());
    }

    public static void cancelPendingAuthentications() {
        for (BiometricPrompt prompt : pendingAuths) {
            prompt.cancelAuthentication();
        }
        pendingAuths.clear();
    }

    public static int getAuthenticationStatus() {
        return BiometricManager.Authenticators.BIOMETRIC_STRONG;
    }

    private static boolean isFirstCheck = true;
    private static boolean fingerprintCachedState = false;

    public static boolean hasFingerprintCached() {
        if (isFirstCheck) {
            reloadFingerprintState();
        }
        return fingerprintCachedState;
    }

    public static void reloadFingerprintState() {
        isFirstCheck = false;
        fingerprintCachedState = hasFingerprintInternal();
    }

    private static boolean hasFingerprintInternal() {
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                FingerprintManagerCompat fingerprintManager = FingerprintManagerCompat.from(ApplicationLoader.applicationContext);
                boolean conditions = fingerprintManager.isHardwareDetected();
                conditions &= fingerprintManager.hasEnrolledFingerprints();
                conditions &= FingerprintController.isKeyReady();
                conditions &= !FingerprintController.checkDeviceFingerprintsChanged();
                return conditions;
            } catch (Throwable e) {
                FileLog.e("Error checking fingerprint availability", e);
            }
        }
        return false;
    }

    // ---------- OctoGram ActionBarOverride.presentFragment ----------

    /**
     * Called first in ActionBarLayout.presentFragment(NavigationParams).
     * Returns true when the fragment is locked: the fingerprint prompt is shown and the fragment is presented
     * after a successful unlock.
     */
    public static boolean interceptPresent(ActionBarLayout layout, INavigationLayout.NavigationParams params) {
        BaseFragment fragment = params.fragment;
        if (fragment == null) {
            return false;
        }
        if (fragment == bypassFragment) {
            bypassFragment = null;
            return false;
        }
        if (!NaConfig.INSTANCE.getBiometricOpenArchive().Bool() && !NaConfig.INSTANCE.getBiometricOpenSecretChats().Bool()
                && !NaConfig.INSTANCE.getBiometricOpenCallsLog().Bool() && !NaConfig.INSTANCE.getBiometricOpenSettings().Bool()) {
            return false;
        }

        boolean mustRequireFingerprint = false;
        if (fragment instanceof CallLogActivity && NaConfig.INSTANCE.getBiometricOpenCallsLog().Bool() && hasFingerprintCached()) {
            mustRequireFingerprint = true;
        } else if (fragment instanceof DialogsActivity && hasFingerprintCached() && fragment.getArguments() != null) {
            if (Objects.equals(fragment.getArguments().getInt("folderId", -1), 1)) {
                mustRequireFingerprint = NaConfig.INSTANCE.getBiometricOpenArchive().Bool();
            }
        } else if (fragment instanceof ChatActivity && hasFingerprintCached() && fragment.getArguments() != null) {
            if (!fragment.getArguments().getBoolean("forceIgnoreLock", false) && !fragment.getArguments().containsKey("start_from_date")) {
                if (fragment.getArguments().containsKey("enc_id")) {
                    mustRequireFingerprint = NaConfig.INSTANCE.getBiometricOpenSecretChats().Bool();
                }
            }
        } else if (isSettingsPage(fragment) && NaConfig.INSTANCE.getBiometricOpenSettings().Bool() && hasFingerprintCached()) {
            mustRequireFingerprint = needToUnlockAfterSettingsActivity(layout, fragment);
        }

        if (!mustRequireFingerprint) {
            return false;
        }
        checkFingerprint(ApplicationLoader.applicationContext, ACTION_OPEN_PAGE, () -> {
            bypassFragment = fragment;
            layout.presentFragment(params);
            if (bypassFragment == fragment) {
                bypassFragment = null;
            }
        });
        return true;
    }

    /** Main tabs (Calls / Settings tab): true when switching to that tab must ask for the fingerprint first. */
    public static boolean isTabLocked(boolean callsTab, boolean settingsTab) {
        if (!hasFingerprintCached()) {
            return false;
        }
        return callsTab && NaConfig.INSTANCE.getBiometricOpenCallsLog().Bool() || settingsTab && NaConfig.INSTANCE.getBiometricOpenSettings().Bool();
    }

    private static boolean needToUnlockAfterSettingsActivity(ActionBarLayout layout, BaseFragment ignored) {
        List<BaseFragment> lastFragment = layout.getFragmentStack();
        for (BaseFragment f : lastFragment) {
            if (f != ignored && isSettingsPage(f)) {
                return false;
            }
            // the Settings tab of the main tabs is not in the stack itself; it was unlocked when it was opened
            if (f != ignored && f instanceof MainTabsActivity && ((MainTabsActivity) f).getCurrentVisibleFragment() instanceof SettingsActivity) {
                return false;
            }
        }
        return true;
    }

    // ---------- OctoGram TelegramSettingsHelper ----------

    private static final Set<String> TELEGRAM_SETTINGS_CLASSES = new HashSet<>(Arrays.asList(
            //BUSINESS
            "GreetMessagesActivity", "OpeningHoursActivity", "BusinessLinksActivity",
            "ChatbotsActivity", "AwayMessagesActivity", "BusinessIntroActivity",
            "LocationActivity", "OpeningHoursDayActivity", "QuickRepliesActivity",
            "PremiumPreviewFragment",

            //STARS
            "StarsIntroActivity",

            //STANDARD
            "WallpapersListActivity", "DataAutoDownloadActivity", "ArchivedStickersActivity",
            "CameraScanActivity", "SessionsActivity", "QrActivity", "ProxyListActivity",
            "FiltersSetupActivity", "DataSettingsActivity", "SaveToGallerySettingsActivity",
            "LanguageSelectActivity", "TwoStepVerificationActivity", "TwoStepVerificationSetupActivity",
            "PrivacyUsersActivity", "LiteModeSettingsActivity", "PassportActivity",
            "ChangeUsernameActivity", "ThemeActivity", "ProxySettingsActivity",
            "NotificationsSettingsActivity", "DataUsage2Activity", "FilterCreateActivity",
            "PrivacyControlActivity", "PeerColorActivity", "ReactionsDoubleTapManageActivity",
            "WebBrowserSettings", "FeaturedStickersActivity", "NotificationsCustomSettingsActivity",
            "StickersActivity", "NotificationsSoundActivity", "CacheControlActivity"
    ));

    public static boolean isSettingsPage(BaseFragment fragment) {
        // the settings screen here is SettingsActivity (OctoGram's base used the own-profile ProfileActivity)
        if (fragment instanceof SettingsActivity) {
            return true;
        }
        return TELEGRAM_SETTINGS_CLASSES.contains(fragment.getClass().getSimpleName()) || isNagramSettings(fragment);
    }

    private static boolean isNagramSettings(BaseFragment fragment) {
        return fragment instanceof BaseNekoSettingsActivity || fragment instanceof BaseNekoXSettingsActivity;
    }
}
