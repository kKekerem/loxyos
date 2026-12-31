/*
 * Copyright (C) 2026 Loxy OS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.loxy.services.guncelleme;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.internal.loxy.LoxyButton;
import com.loxy.common.LoxyDesign;
import com.loxy.common.OneUICollapsingHeaderHelper;
import com.loxy.parca.ParcaBolum;
import com.loxy.parca.ParcaDugme;
import com.loxy.parca.ParcaIndirmeHalkasi;
import com.loxy.parca.ParcaSatir;
import com.loxy.parca.ParcaSembol;
import com.loxy.parca.ParcaSoru;
import com.loxy.parca.ParcaYazi;
import com.loxy.services.R;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Settings → Sistem → Sistem güncellemesi (android.settings.SYSTEM_UPDATE_SETTINGS): the one place for every Loxy
 * update — system, features, apps. The top third is the viewing area (title + state, nothing to touch); below it
 * the updates on offer, the two actions, the three update settings and the server they come from. No version strings, nothing invented: only
 * what the signed list on the server offers. Every piece is a part of Loxy Stüdyo: lists, switches, the download ring.
 */
public class GuncellemeEkrani extends Activity implements GuncellemeYoneticisi.Dinleyici {

    private GuncellemeYoneticisi mY;
    private TextView mDurumYazisi;
    private LinearLayout mListe;
    private LoxyButton mHepsi;
    /** What the rows show now; the same rows stay while only their bars move. */
    private String mGorunen = "";
    private ParcaBolum mAyarlar;
    private LinearLayout mSunucular;
    private String mGorunenSunucu;
    /** The rings on show, by update: their springs run on between two reports. */
    private final Map<String, ParcaIndirmeHalkasi> mHalkalar = new HashMap<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        mY = GuncellemeYoneticisi.al(this);
        Context c = this;
        FrameLayout kok = new FrameLayout(c);
        kok.setBackgroundColor(LoxyDesign.bg(c));
        ScrollView kaydir = new ScrollView(c);
        kaydir.setFillViewport(true);
        kaydir.setClipToPadding(false);
        LinearLayout sutun = new LinearLayout(c);
        sutun.setOrientation(LinearLayout.VERTICAL);
        int y16 = dp(16);
        sutun.setPadding(y16, 0, y16, dp(32));
        kaydir.addView(sutun, new ViewGroup.LayoutParams(-1, -2));
        kok.addView(kaydir, new FrameLayout.LayoutParams(-1, -1));

        // viewing area: the top third holds only the title and the state
        FrameLayout alan = new FrameLayout(c);
        LinearLayout baslik = new LinearLayout(c);
        baslik.setOrientation(LinearLayout.VERTICAL);
        TextView buyuk = yazi(c, ParcaYazi.Stil.BUYUK_BASLIK, true);
        mDurumYazisi = yazi(c, ParcaYazi.Stil.ALT_BASLIK, false);
        baslik.addView(buyuk);
        baslik.addView(mDurumYazisi);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        blp.bottomMargin = dp(24);
        blp.leftMargin = dp(8);
        alan.addView(baslik, blp);
        sutun.addView(alan, new LinearLayout.LayoutParams(-1, OneUICollapsingHeaderHelper.getViewingAreaHeight(c)));
        OneUICollapsingHeaderHelper.setupViewingArea(alan, buyuk, mDurumYazisi,
                getString(R.string.guncelleme_baslik), "");
        OneUICollapsingHeaderHelper.attachScrollListener(kaydir, buyuk, mDurumYazisi, null);

        // what is on offer
        mListe = new LinearLayout(c);
        mListe.setOrientation(LinearLayout.VERTICAL);
        sutun.addView(mListe, new LinearLayout.LayoutParams(-1, -2));

        // actions
        LinearLayout dugmeler = new LinearLayout(c);
        dugmeler.setOrientation(LinearLayout.HORIZONTAL);
        dugmeler.setGravity(Gravity.CENTER_HORIZONTAL);
        dugmeler.setClipChildren(false); // a pressed button grows past its place
        sutun.setClipChildren(false);
        LoxyButton denetle = new LoxyButton(c);
        denetle.setText(R.string.guncelleme_denetle);
        denetle.setOnClickListener(v -> mY.denetle());
        mHepsi = new LoxyButton(c).setKind(LoxyButton.KIND_PRIMARY);
        mHepsi.setText(R.string.guncelleme_hepsini);
        mHepsi.setOnClickListener(v -> mY.hepsiniKur());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, -2, 1f);
        dlp.setMargins(dp(4), dp(16), dp(4), dp(8));
        dugmeler.addView(denetle, dlp);
        dugmeler.addView(mHepsi, new LinearLayout.LayoutParams(dlp));
        sutun.addView(dugmeler, new LinearLayout.LayoutParams(-1, -2));

        // the three update settings
        mAyarlar = new ParcaBolum(c).baslik(getString(R.string.guncelleme_ayarlar)).ayirici(false);
        anahtar(R.string.guncelleme_otomatik_denetle, R.string.guncelleme_otomatik_denetle_ozet,
                GuncellemeYoneticisi.AYAR_DENETLE);
        anahtar(R.string.guncelleme_otomatik_uygulama, R.string.guncelleme_otomatik_uygulama_ozet,
                GuncellemeYoneticisi.AYAR_OTOMATIK);
        anahtar(R.string.guncelleme_yalniz_wifi, 0, GuncellemeYoneticisi.AYAR_WIFI);
        sutun.addView(mAyarlar, new LinearLayout.LayoutParams(-1, -2));

        // where updates come from
        mSunucular = new LinearLayout(c);
        mSunucular.setOrientation(LinearLayout.VERTICAL);
        sutun.addView(mSunucular, new LinearLayout.LayoutParams(-1, -2));

        kok.setOnApplyWindowInsetsListener((v, ins) -> {
            android.graphics.Insets s = ins.getInsets(WindowInsets.Type.systemBars());
            kaydir.setPadding(s.left, s.top, s.right, s.bottom);
            return WindowInsets.CONSUMED;
        });
        setContentView(kok);
        // light theme: dark status / navigation icons over the white page
        if (LoxyDesign.theme(c) == LoxyDesign.THEME_LIGHT && getWindow().getInsetsController() != null) {
            int acik = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getInsetsController().setSystemBarsAppearance(acik, acik);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mY.dinle(this);
        degisti();
        // opening the page is asking: look at the server unless it was just done
        if (System.currentTimeMillis() - mY.sonDenetim() > 60_000 && !mY.denetleniyor()) mY.denetle();
    }

    @Override
    protected void onStop() {
        mY.birak(this);
        super.onStop();
    }

    // ------------------------------------------------------------------ state → views

    @Override
    public void degisti() {
        List<GuncellemeBildirimi.Oge> l = mY.sunulan();
        int bekleyen = 0;
        StringBuilder gorunen = new StringBuilder();
        for (GuncellemeBildirimi.Oge g : l) {
            GuncellemeYoneticisi.Durum d = mY.durum(g);
            if (d.asama != GuncellemeYoneticisi.KURULDU && d.asama != GuncellemeYoneticisi.YENIDEN_BASLAT) bekleyen++;
            gorunen.append(g.anahtar()).append('|').append(d.asama).append('|').append(d.hata).append('\n');
        }
        if (gorunen.toString().equals(mGorunen)) {
            // a download moves many times a second: only its ring follows, the rows (and a pressed button) stay
            for (GuncellemeBildirimi.Oge g : l) {
                ParcaIndirmeHalkasi h = mHalkalar.get(g.anahtar());
                if (h != null && h.durum() == ParcaIndirmeHalkasi.Durum.INIYOR) h.ilerleme(mY.durum(g).ilerleme);
            }
        } else {
            mGorunen = gorunen.toString();
            mListe.removeAllViews();
            for (int i = 0; i < l.size(); i++) mListe.addView(oge(i, l.get(i), mY.durum(l.get(i))));
        }
        sunucular();
        String durum;
        if (mY.denetleniyor()) durum = getString(R.string.guncelleme_denetleniyor);
        else if (mY.denetimHatasi() != null) durum = mY.denetimHatasi();
        else if (bekleyen > 0) durum = getString(R.string.guncelleme_hazir, bekleyen);
        else if (mY.sonDenetim() > 0) durum = getString(R.string.guncelleme_guncel);
        else durum = "";
        mDurumYazisi.setText(durum);
        mDurumYazisi.setVisibility(durum.isEmpty() ? View.GONE : View.VISIBLE);
        mHepsi.setVisibility(bekleyen > 1 ? View.VISIBLE : View.GONE);
        long son = mY.sonDenetim();
        mAyarlar.dipnot(getString(R.string.guncelleme_son_denetim, son > 0
                ? DateUtils.getRelativeTimeSpanString(son, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                : getString(R.string.guncelleme_hic)));
    }

    /** The servers, one of them chosen: Loxy's own by its name, the user's by their addresses (held: change or remove). */
    private void sunucular() {
        List<String> l = mY.sunucular();
        String gorunen = l + mY.sunucu();
        if (gorunen.equals(mGorunenSunucu)) return;
        mGorunenSunucu = gorunen;
        mSunucular.removeAllViews();
        ParcaBolum b = new ParcaBolum(this).baslik(getString(R.string.guncelleme_sunucu)).ayirici(false);
        for (String s : l) {
            ParcaSatir r = b.satir(s.equals(GuncellemeSunucusu.VARSAYILAN_ADRES)
                    ? getString(R.string.guncelleme_sunucu_loxy) : s.substring(s.indexOf("://") + 3));
            if (s.equals(GuncellemeSunucusu.VARSAYILAN_ADRES)) continue;
            r.setOnLongClickListener(v -> {
                sunucuSor(s);
                return true;
            });
        }
        b.tekSecim(l.indexOf(mY.sunucu()), (bolum, i) -> mY.sunucuSec(l.get(i)));
        mSunucular.addView(b, new LinearLayout.LayoutParams(-1, -2));
        ParcaBolum ekle = new ParcaBolum(this).ayirici(false).dipnot(getString(R.string.guncelleme_sunucu_not));
        ekle.satir(getString(R.string.guncelleme_sunucu_ekle)).sembol(ParcaSembol.ARTI)
                .setOnClickListener(v -> sunucuSor(null));
        mSunucular.addView(ekle, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Asks for a server's address; [eski] = the one being changed. */
    private void sunucuSor(String eski) {
        ParcaSoru s = new ParcaSoru(this, getString(eski == null ? R.string.guncelleme_sunucu_ekle : R.string.guncelleme_sunucu_degistir))
                .text(getString(R.string.guncelleme_sunucu_adres), eski, 200, getString(R.string.guncelleme_sunucu_bos))
                .address(a -> GuncellemeSunucusu.duzelt(a) == null ? getString(R.string.guncelleme_sunucu_yanlis) : null);
        if (eski != null) s.remove(getString(R.string.guncelleme_sunucu_sil), () -> mY.sunucuSil(eski));
        s.show(getString(R.string.guncelleme_sunucu_kullan), (adres, i) -> {
            String yeni = GuncellemeSunucusu.duzelt(adres);
            if (eski != null && !eski.equals(yeni)) mY.sunucuSil(eski);
            mY.sunucuSec(yeni);
        });
    }

    /** One update: its name, what it is and how large, its button or ring; under the card what it brings, or why it failed. */
    private View oge(int sira, GuncellemeBildirimi.Oge g, GuncellemeYoneticisi.Durum d) {
        ParcaBolum b = new ParcaBolum(this).ayirici(false);
        if (sira == 0) b.baslik(getString(R.string.guncelleme_hazir_baslik));
        boolean hata = d.asama == GuncellemeYoneticisi.HATA && d.hata != null;
        b.dipnot(hata ? d.hata : TextUtils.isEmpty(g.notlar) ? null : g.notlar);
        String tur = getString(g.tur == GuncellemeBildirimi.TUR_SISTEM ? R.string.guncelleme_tur_sistem
                : g.tur == GuncellemeBildirimi.TUR_OZELLIK ? R.string.guncelleme_tur_ozellik
                : R.string.guncelleme_tur_uygulama);
        String ad = asamaAdi(d.asama);
        ParcaSatir r = b.satir(g.baslik)
                .alt((ad.isEmpty() ? tur : ad) + " · " + Formatter.formatShortFileSize(this, g.boyut));
        switch (d.asama) {
            case GuncellemeYoneticisi.HAZIR:
                mHalkalar.remove(g.anahtar());
                ParcaDugme kur = new ParcaDugme(this).tur(ParcaDugme.Tur.IKINCIL).boy(ParcaDugme.Boy.KUCUK)
                        .yazi(getString(R.string.guncelleme_kur));
                kur.setOnClickListener(v -> mY.kur(g));
                r.ozel(kur);
                break;
            case GuncellemeYoneticisi.KURULDU:
            case GuncellemeYoneticisi.YENIDEN_BASLAT:
                mHalkalar.remove(g.anahtar());
                break;
            default:
                r.ozel(halka(g, d));
                break;
        }
        return b;
    }

    /** The ring of an update: how far it is, a tap stops it; after a failure a tap tries again. */
    private ParcaIndirmeHalkasi halka(GuncellemeBildirimi.Oge g, GuncellemeYoneticisi.Durum d) {
        ParcaIndirmeHalkasi h = mHalkalar.get(g.anahtar());
        if (h == null) {
            h = new ParcaIndirmeHalkasi(this).dinleyici((v, durum) -> {
                if (durum == ParcaIndirmeHalkasi.Durum.INIYOR) mY.durdur();
                else if (durum == ParcaIndirmeHalkasi.Durum.HATA) mY.kur(g);
            });
            mHalkalar.put(g.anahtar(), h);
        }
        if (h.getParent() != null) ((ViewGroup) h.getParent()).removeView(h);
        if (d.asama == GuncellemeYoneticisi.HATA) {
            h.durum(ParcaIndirmeHalkasi.Durum.HATA);
        } else if (d.asama == GuncellemeYoneticisi.INIYOR) {
            h.durum(ParcaIndirmeHalkasi.Durum.INIYOR).ilerleme(d.ilerleme);
        } else {
            // checking and installing: how long that takes is not known
            h.durum(ParcaIndirmeHalkasi.Durum.BEKLIYOR);
        }
        return h;
    }

    private String asamaAdi(int a) {
        switch (a) {
            case GuncellemeYoneticisi.INIYOR:
                return getString(R.string.guncelleme_iniyor);
            case GuncellemeYoneticisi.DOGRULANIYOR:
                return getString(R.string.guncelleme_dogrulaniyor);
            case GuncellemeYoneticisi.KURULUYOR:
                return getString(R.string.guncelleme_kuruluyor);
            case GuncellemeYoneticisi.KURULDU:
                return getString(R.string.guncelleme_kuruldu);
            case GuncellemeYoneticisi.YENIDEN_BASLAT:
                return getString(R.string.guncelleme_yeniden_baslat);
            default:
                return "";
        }
    }

    // ------------------------------------------------------------------ pieces

    /** A switch of [ayar]; what it does stands on the row's second line. */
    private void anahtar(int baslik, int ozet, String ayar) {
        ParcaSatir r = mAyarlar.satir(getString(baslik)).aksesuar(ParcaSatir.Aksesuar.ANAHTAR);
        if (ozet != 0) r.alt(getString(ozet));
        r.anahtar().setChecked(mY.ayar(ayar, true), false);
        r.anahtar().setDinleyici((a, acik) -> mY.ayarla(ayar, acik));
    }

    private TextView yazi(Context c, ParcaYazi.Stil stil, boolean birincil) {
        TextView t = ParcaYazi.uygula(new TextView(c), stil);
        t.setTextColor(birincil ? LoxyDesign.textPrimary(c) : LoxyDesign.textSecondary(c));
        return t;
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
