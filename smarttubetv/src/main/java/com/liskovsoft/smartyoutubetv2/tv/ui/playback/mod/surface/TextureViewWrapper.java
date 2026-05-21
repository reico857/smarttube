package com.liskovsoft.smartyoutubetv2.tv.ui.playback.mod.surface;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.view.LayoutInflater;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.TextureView;
import android.view.TextureView.SurfaceTextureListener;
import android.view.View;
import android.view.ViewGroup;
import com.liskovsoft.smartyoutubetv2.tv.R;

public class TextureViewWrapper implements SurfaceWrapper {
    private int mState = SURFACE_NOT_CREATED;
    private final TextureView mVideoSurface;
    private final TextureViewSurfaceHolder mSurfaceHolder;
    private SurfaceHolder.Callback mMediaPlaybackCallback;

    @SuppressLint("WrongConstant")
    public TextureViewWrapper(Context context, ViewGroup root) {
        mVideoSurface = (TextureView) LayoutInflater.from(context).inflate(
                R.layout.lb_video_texture, root, false);
        mSurfaceHolder = new TextureViewSurfaceHolder(null);
        mVideoSurface.setSurfaceTextureListener(new SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                mSurfaceHolder.setSurface(new Surface(surface));
                mState = SURFACE_CREATED;
                if (mMediaPlaybackCallback != null) {
                    mMediaPlaybackCallback.surfaceCreated(mSurfaceHolder);
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
                if (mMediaPlaybackCallback != null && mSurfaceHolder.getSurface() != null) {
                    mMediaPlaybackCallback.surfaceChanged(mSurfaceHolder, 4, width, height);
                }
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                if (mMediaPlaybackCallback != null && mSurfaceHolder.getSurface() != null) {
                    mMediaPlaybackCallback.surfaceDestroyed(mSurfaceHolder);
                }
                mSurfaceHolder.releaseSurface();
                mState = SURFACE_NOT_CREATED;

                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {

            }
        });
    }

    @Override
    public void setSurfaceHolderCallback(SurfaceHolder.Callback callback) {
        mMediaPlaybackCallback = callback;

        if (callback != null && mState == SURFACE_CREATED && mSurfaceHolder.getSurface() != null) {
            mMediaPlaybackCallback.surfaceCreated(mSurfaceHolder);
        }
    }

    @Override
    public View getSurfaceView() {
        return mVideoSurface;
    }

    @Override
    public void release() {
        mMediaPlaybackCallback = null;
        mSurfaceHolder.releaseSurface();
        mState = SURFACE_NOT_CREATED;
        mVideoSurface.setSurfaceTextureListener(null);
    }
}
