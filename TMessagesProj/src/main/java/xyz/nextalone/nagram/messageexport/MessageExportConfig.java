/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @exteraGram, 2022-2026

 Licensed under the GNU GPL v. 3 or later, with the additional terms
 in ADDITIONAL_TERMS.md at the root of the repository.

*/

package xyz.nextalone.nagram.messageexport;

import xyz.nextalone.nagram.NaConfig;

// Nagram: the four message export preferences exteraGram keeps in ExteraConfig
// (messageExportWatermark/Source/Authors/Time, same defaults), stored in NaConfig instead.
public final class MessageExportConfig {

    private MessageExportConfig() {
    }

    public static boolean getMessageExportWatermark() {
        return NaConfig.INSTANCE.getMessageExportWatermark().Bool();
    }

    public static void setMessageExportWatermark(boolean value) {
        NaConfig.INSTANCE.getMessageExportWatermark().setConfigBool(value);
    }

    public static boolean getMessageExportSource() {
        return NaConfig.INSTANCE.getMessageExportSource().Bool();
    }

    public static void setMessageExportSource(boolean value) {
        NaConfig.INSTANCE.getMessageExportSource().setConfigBool(value);
    }

    public static boolean getMessageExportAuthors() {
        return NaConfig.INSTANCE.getMessageExportAuthors().Bool();
    }

    public static void setMessageExportAuthors(boolean value) {
        NaConfig.INSTANCE.getMessageExportAuthors().setConfigBool(value);
    }

    public static boolean getMessageExportTime() {
        return NaConfig.INSTANCE.getMessageExportTime().Bool();
    }

    public static void setMessageExportTime(boolean value) {
        NaConfig.INSTANCE.getMessageExportTime().setConfigBool(value);
    }
}
