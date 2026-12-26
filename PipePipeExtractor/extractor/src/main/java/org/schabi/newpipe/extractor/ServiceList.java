package org.schabi.newpipe.extractor;

import org.schabi.newpipe.extractor.services.acfun.AcFunService;
import org.schabi.newpipe.extractor.services.bilibili.BilibiliService;
import org.schabi.newpipe.extractor.services.dailymotion.DailymotionService;
import org.schabi.newpipe.extractor.services.douyu.DouyuService;
import org.schabi.newpipe.extractor.services.facebook.FacebookService;
import org.schabi.newpipe.extractor.services.instagram.InstagramService;
import org.schabi.newpipe.extractor.services.iqiyi.IqiyiService;
import org.schabi.newpipe.extractor.services.sohu.SohuService;
import org.schabi.newpipe.extractor.services.odysee.OdyseeService;
import org.schabi.newpipe.extractor.services.rumble.RumbleService;
import org.schabi.newpipe.extractor.services.vimeo.VimeoService;
import org.schabi.newpipe.extractor.services.weibo.WeiboService;
import org.schabi.newpipe.extractor.services.xiaohongshu.XiaohongshuService;
import org.schabi.newpipe.extractor.services.youtube.YoutubeService;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/*
 * Copyright (C) Christian Schabesberger 2018 <chris.schabesberger@mailbox.org>
 * ServiceList.java is part of NewPipe.
 *
 * NewPipe is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * NewPipe is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with NewPipe.  If not, see <http://www.gnu.org/licenses/>.
 */

/**
 * Registry of the available services: the built-in ones plus any service registered at
 * runtime by a plugin host through {@link #register(StreamingService)}.
 *
 * <p>Service ids are not list indexes. Ids 1 to 4 belonged to services that are now
 * distributed as plugins and are kept reserved for them.</p>
 */
@SuppressWarnings({"ConstantName", "InnerAssignment"}) // keep unusual names and inner assignments
public final class ServiceList {
    private ServiceList() {
        //no instance
    }

    public static final YoutubeService YouTube;
    public static final NiconicoService NicoNico;
    public static final BilibiliService BiliBili;
    // Link-only services: pasted public links work, no search/feed.
    public static final XiaohongshuService Xiaohongshu;
    public static final WeiboService Weibo;
    // Global Hub sources: native feed + search + stream, no login/browser.
    public static final DailymotionService Dailymotion;
    public static final OdyseeService Odysee;
    public static final AcFunService AcFun;
    public static final RumbleService Rumble;
    public static final VimeoService Vimeo;
    // Link-only probe sources: pasted public links only; DRM/VIP/geo/login
    // content fails clearly, never bypassed.
    public static final IqiyiService Iqiyi;
    public static final SohuService Sohu;
    public static final DouyuService Douyu;
    // Link-only social: pasted public reel/video links only. Feed/shorts
    // browsing needs login/API token - not done, not faked.
    public static final InstagramService Instagram;
    public static final FacebookService Facebook;

    /**
     * Built-in services. When creating a new built-in service, give it the next free id
     * below {@link #FIRST_DYNAMIC_PLUGIN_ID}.
     */
    private static final List<StreamingService> BUILT_IN = Collections.unmodifiableList(
            Arrays.asList(
                    YouTube = new YoutubeService(0),
                    BiliBili = new BilibiliService(5),
                    NicoNico = new NiconicoService(6),
                    Xiaohongshu = new XiaohongshuService(7),
                    Weibo = new WeiboService(8),
                    Dailymotion = new DailymotionService(9),
                    Odysee = new OdyseeService(10),
                    AcFun = new AcFunService(11),
                    Rumble = new RumbleService(12),
                    Vimeo = new VimeoService(13),
                    Iqiyi = new IqiyiService(14),
                    Sohu = new SohuService(15),
                    Douyu = new DouyuService(16),
                    Instagram = new InstagramService(17),
                    Facebook = new FacebookService(18)
            ));

    /**
     * Ids assigned by hosts to plugins that were never built-in start here.
     */
    public static final int FIRST_DYNAMIC_PLUGIN_ID = 1000;

    private static final Object LOCK = new Object();
    // copy-on-write so that readers never need to lock
    private static volatile List<StreamingService> services = BUILT_IN;

    /**
     * @return an unmodifiable snapshot of all the available services
     */
    public static List<StreamingService> all() {
        return services;
    }

    public static List<StreamingService> builtIn() {
        return BUILT_IN;
    }

    /**
     * Add a service provided by a plugin.
     *
     * @throws IllegalArgumentException if a service with the same id or name already exists
     */
    public static void register(@Nonnull final StreamingService service) {
        if (service == null || service.getServiceInfo() == null) {
            throw new IllegalArgumentException("Service must not be null");
        }
        synchronized (LOCK) {
            for (final StreamingService s : services) {
                if (s.getServiceId() == service.getServiceId()) {
                    throw new IllegalArgumentException(
                            "Service id already registered: " + service.getServiceId());
                }
                if (java.util.Objects.equals(s.getServiceInfo().getName(),
                        service.getServiceInfo().getName())) {
                    throw new IllegalArgumentException(
                            "Service name already registered: "
                                    + service.getServiceInfo().getName());
                }
            }
            final List<StreamingService> copy = new ArrayList<>(services);
            copy.add(service);
            services = Collections.unmodifiableList(copy);
        }
    }

    /**
     * Remove a service previously added with {@link #register(StreamingService)}.
     * Built-in services cannot be removed.
     */
    public static void unregister(final int serviceId) {
        synchronized (LOCK) {
            final List<StreamingService> copy = new ArrayList<>(services);
            copy.removeIf(s -> s.getServiceId() == serviceId && !BUILT_IN.contains(s));
            services = Collections.unmodifiableList(copy);
        }
    }

    @Nullable
    public static StreamingService getById(final int serviceId) {
        for (final StreamingService s : services) {
            if (s.getServiceId() == serviceId) {
                return s;
            }
        }
        return null;
    }
}
