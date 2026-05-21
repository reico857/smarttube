package com.liskovsoft.smartyoutubetv2.tv.ui.playback.mod.surface;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.view.LayoutInflater;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.TextureView.SurfaceTextureListener;
import android.view.View;
import android.view.ViewGroup;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.tv.R;

public class TextureViewWrapper implements SurfaceWrapper {
    private static final String TAG = "TextureViewWrapper";
    private int mState = SURFACE_NOT_CREATED;
    private final TextureView mVideoSurface;
    private SurfaceHolder.Callback mMediaPlaybackCallback;
    private SurfaceTexture mCurrentSurfaceTexture;
    private Surface mCurrentSurface;

    @SuppressLint("WrongConstant")
    public TextureViewWrapper(Context context, ViewGroup root) {
        mVideoSurface = (TextureView) LayoutInflater.from(context).inflate(
                R.layout.lb_video_texture, root, false);
        mVideoSurface.setSurfaceTextureListener(new SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                Log.d(TAG, "onSurfaceTextureAvailable: Surface created");
                mCurrentSurfaceTexture = surface;
                mCurrentSurface = new Surface(surface);
                if (mMediaPlaybackCallback != null) {
                    mMediaPlaybackCallback.surfaceCreated(new TextureViewSurfaceHolder(mCurrentSurface));
                }
                mState = SURFACE_CREATED;
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
                Log.d(TAG, "onSurfaceTextureSizeChanged: " + width + "x" + height);
                if (mMediaPlaybackCallback != null && mCurrentSurface != null) {
                    mMediaPlaybackCallback.surfaceChanged(new TextureViewSurfaceHolder(mCurrentSurface), 4, width, height);
                }
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                Log.d(TAG, "onSurfaceTextureDestroyed: Surface destroyed");
                if (mMediaPlaybackCallback != null && mCurrentSurface != null) {
                    mMediaPlaybackCallback.surfaceDestroyed(new TextureViewSurfaceHolder(mCurrentSurface));
                }
                mState = SURFACE_NOT_CREATED;
                
                // Release surface resources
                if (mCurrentSurface != null) {
                    mCurrentSurface.release();
                    mCurrentSurface = null;
                }
                mCurrentSurfaceTexture = null;

                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {

            }
        });
    }

    /**
     * Adds {@link SurfaceHolder.Callback} to {@link SurfaceView}.
     */
    public void setSurfaceHolderCallback(SurfaceHolder.Callback callback) {
        Log.d(TAG, "setSurfaceHolderCallback: " + (callback != null ? "Setting callback" : "Clearing callback"));
        mMediaPlaybackCallback = callback;

        if (callback != null) {
            if (mState == SURFACE_CREATED && mCurrentSurface != null) {
                Log.d(TAG, "setSurfaceHolderCallback: Surface already created, calling surfaceCreated");
                mMediaPlaybackCallback.surfaceCreated(new TextureViewSurfaceHolder(mCurrentSurface));
            }
        }
    }

    @Override
    public View getSurfaceView() {
        return mVideoSurface;
    }
}
