package com.fongmi.android.tv.player.extractor;

import android.net.Uri;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.LiveConfig;
import com.fongmi.android.tv.bean.Core;
import com.fongmi.android.tv.exception.ExtractException;
import com.fongmi.android.tv.setting.LiveSetting;
import com.fongmi.android.tv.utils.ResUtil;
import com.github.catvod.net.Download;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.UriUtil;
import com.google.common.util.concurrent.SettableFuture;
import com.google.gson.JsonObject;
import com.orhanobut.logger.Logger;
import com.tvbus.engine.Listener;
import com.tvbus.engine.TVCore;

import java.io.File;

public class TVBus implements Source.Extractor {

    private static final String TAG = TVBus.class.getSimpleName();
    private Session session;
    private Core core;

    @Override
    public boolean match(Uri uri) {
        return "tvbus".equals(UriUtil.scheme(uri));
    }

    private Session init(Core core) throws ExtractException {
        try {
            App.get().setHook(core.getHook());
            return new Session(getPath(core.getSo()), core);
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            ExtractException error = new ExtractException(ResUtil.getString(R.string.error_play_url));
            error.initCause(e);
            throw error;
        } finally {
            App.get().setHook(null);
        }
    }

    private String getPath(String url) {
        File so = new File(Path.so(), UriUtil.path(url));
        if (!Path.exists(so)) Download.create(url, so).get();
        return so.getAbsolutePath();
    }

    @Override
    public String fetch(String url) throws Exception {
        Core config = LiveConfig.get().getHome().getCore();
        if (core != null && !core.equals(config)) change();
        if (session == null) session = init(core = config);
        return session.fetch(url);
    }

    private void change() throws Exception {
        LiveSetting.putBoot(true);
        App.post(() -> System.exit(0), 100);
        throw new ExtractException(ResUtil.getString(R.string.error_play_url));
    }

    @Override
    public void stop() {
        if (session != null) session.tvcore.stop();
    }

    @Override
    public void exit() {
        Session session = this.session;
        this.session = null;
        if (session != null) session.tvcore.quit();
    }

    private static class Session implements Listener {

        private final TVCore tvcore;
        private volatile SettableFuture<String> pending;

        Session(String path, Core core) {
            tvcore = new TVCore(path);
            try {
                tvcore.listener(this).auth(core.getAuth()).name(core.getName()).pass(core.getPass()).domain(core.getDomain()).broker(core.getBroker());
                for (Core.Option option : core.getOption()) tvcore.option(option.getKey(), option.getValues());
                tvcore.serv(0).play(8902).mode(1).init();
            } catch (RuntimeException | Error e) {
                tvcore.quit();
                throw e;
            }
        }

        String fetch(String url) throws Exception {
            SettableFuture<String> result = SettableFuture.create();
            pending = result;
            tvcore.start(url);
            String hls = result.get();
            if (hls.startsWith("-")) throw new ExtractException(ResUtil.getString(R.string.error_play_tvbus, hls));
            return hls;
        }

        private void complete(String result) {
            SettableFuture<String> pending = this.pending;
            if (pending != null) pending.set(result);
        }

        @Override
        public void onPrepared(String result) {
            Logger.t(TAG).d(result);
            JsonObject json = App.gson().fromJson(result, JsonObject.class);
            if (json.get("hls") != null) complete(json.get("hls").getAsString());
        }

        @Override
        public void onStop(String result) {
            Logger.t(TAG).d(result);
            JsonObject json = App.gson().fromJson(result, JsonObject.class);
            String errno = json.get("errno").getAsString();
            if (errno.startsWith("-")) complete(errno);
        }

        @Override
        public void onInited(String result) {
            Logger.t(TAG).d(result);
        }

        @Override
        public void onStart(String result) {
            Logger.t(TAG).d(result);
        }

        @Override
        public void onInfo(String result) {
        }

        @Override
        public void onQuit(String result) {
        }
    }
}
