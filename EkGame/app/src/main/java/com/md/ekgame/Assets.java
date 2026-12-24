package com.md.ekgame;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/** Premium image assets: menu preview plate, mode scene plates, hero sprites. */
public final class Assets {
    public final Bitmap menuBg;
    public final Bitmap[] plates = new Bitmap[6];  // by mode id 1..5
    public final Bitmap[] heroes = new Bitmap[6];  // by mode id 1..5
    public final Bitmap truckRear;

    public Assets(Resources res) {
        menuBg = load(res, R.drawable.menu_bg);
        plates[GameView.PASSPORT] = load(res, R.drawable.plate_passport);
        plates[GameView.BIDDUT] = load(res, R.drawable.plate_biddut);
        plates[GameView.PIDAN] = load(res, R.drawable.plate_medical);
        plates[GameView.HOSPITAL] = load(res, R.drawable.plate_hospital);
        plates[GameView.TRUCK] = load(res, R.drawable.plate_truck);
        heroes[GameView.PASSPORT] = load(res, R.drawable.hero_passport);
        heroes[GameView.BIDDUT] = load(res, R.drawable.hero_biddut);
        heroes[GameView.PIDAN] = load(res, R.drawable.hero_pidan);
        heroes[GameView.HOSPITAL] = load(res, R.drawable.hero_hospital);
        heroes[GameView.TRUCK] = load(res, R.drawable.hero_truck);
        truckRear = load(res, R.drawable.truck_rear);
    }

    private static Bitmap load(Resources res, int id) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        return BitmapFactory.decodeResource(res, id, o);
    }
}
