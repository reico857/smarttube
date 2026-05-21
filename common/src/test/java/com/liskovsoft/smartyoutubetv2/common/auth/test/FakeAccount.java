package com.liskovsoft.smartyoutubetv2.common.auth.test;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;

import java.util.Objects;

public class FakeAccount implements Account {
    private final String mName;
    private final String mEmail;
    private final String mAvatarUrl;
    private boolean mSelected;

    private FakeAccount(String name, String email, String avatarUrl, boolean selected) {
        mName = name;
        mEmail = email;
        mAvatarUrl = avatarUrl;
        mSelected = selected;
    }

    public static FakeAccount create(String name, String email) {
        return new FakeAccount(name, email, "https://example.com/avatar/" + name, false);
    }

    public static FakeAccount createSelected(String name, String email) {
        return new FakeAccount(name, email, "https://example.com/avatar/" + name, true);
    }

    @Override
    public String getName() {
        return mName;
    }

    @Override
    public String getEmail() {
        return mEmail;
    }

    @Override
    public String getAvatarImageUrl() {
        return mAvatarUrl;
    }

    @Override
    public boolean isSelected() {
        return mSelected;
    }

    public void setSelected(boolean selected) {
        mSelected = selected;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FakeAccount)) return false;
        FakeAccount that = (FakeAccount) o;
        return Objects.equals(mName, that.mName) && Objects.equals(mEmail, that.mEmail);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mName, mEmail);
    }

    @Override
    public String toString() {
        return "FakeAccount{name='" + mName + "', email='" + mEmail + "', selected=" + mSelected + '}';
    }
}