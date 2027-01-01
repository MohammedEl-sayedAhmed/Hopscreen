package io.github.mohammedelsayedahmed.hopscreen.carscreen;

/**
 * The flat made-up widget, with a dark ground. Only the name that a person reads says "forecast": the name in the code
 * has no word for weather.
 */
public class MadeUpFlatWidget extends MadeUpWeatherWidget {
    @Override
    protected boolean dark() {
        return true;
    }
}
