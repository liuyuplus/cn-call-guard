package app.cncallguard;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.Contacts;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.Directory;
import android.provider.ContactsContract.PhoneLookup;

public class CallDirectoryProvider extends ContentProvider {
    private static final int MATCH_DIRECTORIES = 1;
    private static final int MATCH_PHONE_LOOKUP = 2;
    private static final int MATCH_CONTACT_LOOKUP = 3;

    private static final String[] DIRECTORY_COLUMNS = new String[]{
            Directory._ID,
            Directory.ACCOUNT_NAME,
            Directory.ACCOUNT_TYPE,
            Directory.DISPLAY_NAME,
            Directory.PACKAGE_NAME,
            Directory.EXPORT_SUPPORT,
            Directory.SHORTCUT_SUPPORT,
            Directory.PHOTO_SUPPORT,
            Directory.DIRECTORY_AUTHORITY
    };

    private static final String[] PHONE_COLUMNS = new String[]{
            Data._ID,
            Data.MIMETYPE,
            Data.CONTACT_ID,
            Contacts._ID,
            Contacts.LOOKUP_KEY,
            Contacts.DISPLAY_NAME,
            PhoneLookup._ID,
            PhoneLookup.DISPLAY_NAME,
            PhoneLookup.NUMBER,
            PhoneLookup.TYPE,
            PhoneLookup.LABEL,
            Phone.NUMBER,
            Phone.TYPE,
            Phone.LABEL
    };

    private UriMatcher matcher;
    private String authority;

    @Override
    public boolean onCreate() {
        authority = getContext().getPackageName() + ".directory";
        matcher = new UriMatcher(UriMatcher.NO_MATCH);
        matcher.addURI(authority, "directories", MATCH_DIRECTORIES);
        matcher.addURI(authority, "phone_lookup/*", MATCH_PHONE_LOOKUP);
        matcher.addURI(authority, "data/phones/filter/*", MATCH_PHONE_LOOKUP);
        matcher.addURI(authority, "contacts/lookup/*", MATCH_CONTACT_LOOKUP);
        matcher.addURI(authority, "contacts/lookup/*/#", MATCH_CONTACT_LOOKUP);
        matcher.addURI(authority, "*", MATCH_PHONE_LOOKUP);
        return true;
    }

    @Override
    public Cursor query(
            Uri uri,
            String[] projection,
            String selection,
            String[] selectionArgs,
            String sortOrder
    ) {
        int match = matcher.match(uri);
        DiagnosticsLog.info("DirectoryProvider query: " + uri + ", match=" + match);
        if (match == MATCH_DIRECTORIES) {
            return directoriesCursor(projection);
        }
        if (match == MATCH_PHONE_LOOKUP) {
            String phoneNumber = uri.getLastPathSegment();
            return phoneCursor(phoneNumber, projection);
        }
        if (match == MATCH_CONTACT_LOOKUP) {
            String lookupKey = uri.getPathSegments().size() >= 3
                    ? uri.getPathSegments().get(2)
                    : "";
            String phoneNumber = lookupKey == null ? "" : lookupKey.replace("cncallguard:", "");
            return phoneCursor(phoneNumber, projection);
        }
        return emptyPhoneCursor(projection);
    }

    private Cursor directoriesCursor(String[] projection) {
        String[] columns = projection == null ? DIRECTORY_COLUMNS : projection;
        MatrixCursor cursor = new MatrixCursor(columns);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            String column = columns[i];
            if (Directory._ID.equals(column)) {
                row[i] = 1L;
            } else if (Directory.ACCOUNT_NAME.equals(column)) {
                row[i] = "CN Call Guard";
            } else if (Directory.ACCOUNT_TYPE.equals(column)) {
                row[i] = getContext().getPackageName();
            } else if (Directory.DISPLAY_NAME.equals(column)) {
                row[i] = "CN Call Guard";
            } else if (Directory.PACKAGE_NAME.equals(column)) {
                row[i] = getContext().getPackageName();
            } else if (Directory.EXPORT_SUPPORT.equals(column)) {
                row[i] = Directory.EXPORT_SUPPORT_NONE;
            } else if (Directory.SHORTCUT_SUPPORT.equals(column)) {
                row[i] = Directory.SHORTCUT_SUPPORT_NONE;
            } else if (Directory.PHOTO_SUPPORT.equals(column)) {
                row[i] = Directory.PHOTO_SUPPORT_NONE;
            } else if (Directory.DIRECTORY_AUTHORITY.equals(column)) {
                row[i] = authority;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    private Cursor phoneCursor(String rawNumber, String[] projection) {
        String[] columns = projection == null ? PHONE_COLUMNS : projection;
        if (rawNumber == null || rawNumber.trim().isEmpty()) {
            return new MatrixCursor(columns);
        }

        DecisionResult result = CallDecisionEngine.evaluate(getContext(), rawNumber);
        if (!shouldExposeToDirectory(result)) {
            return new MatrixCursor(columns);
        }

        long rowId = stablePositiveId(result.displayNumber());
        MatrixCursor cursor = new MatrixCursor(columns);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            String column = columns[i];
            if (Data._ID.equals(column) || Contacts._ID.equals(column)
                    || Data.CONTACT_ID.equals(column) || PhoneLookup._ID.equals(column)) {
                row[i] = rowId;
            } else if (Data.MIMETYPE.equals(column)) {
                row[i] = Phone.CONTENT_ITEM_TYPE;
            } else if (Contacts.LOOKUP_KEY.equals(column)) {
                row[i] = "cncallguard:" + result.displayNumber();
            } else if (Contacts.DISPLAY_NAME.equals(column) || PhoneLookup.DISPLAY_NAME.equals(column)) {
                row[i] = result.label;
            } else if (PhoneLookup.NUMBER.equals(column) || Phone.NUMBER.equals(column)) {
                row[i] = result.displayNumber();
            } else if (PhoneLookup.TYPE.equals(column) || Phone.TYPE.equals(column)) {
                row[i] = Phone.TYPE_CUSTOM;
            } else if (PhoneLookup.LABEL.equals(column) || Phone.LABEL.equals(column)) {
                row[i] = result.reason;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    private boolean shouldExposeToDirectory(DecisionResult result) {
        if (result == null || result.label == null || result.label.trim().isEmpty()) {
            return false;
        }
        if ("普通号码".equals(result.label) || "大陆手机号".equals(result.label)) {
            return false;
        }
        return result.shouldNotify() || "白名单".equals(result.label);
    }

    private Cursor emptyPhoneCursor(String[] projection) {
        return new MatrixCursor(projection == null ? PHONE_COLUMNS : projection);
    }

    private long stablePositiveId(String value) {
        String safeValue = value == null ? "" : value;
        return (safeValue.hashCode() & 0x7fffffffL) + 1L;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
