package com.example.roomclimate.ui;

import androidx.core.util.Pair;

import com.example.roomclimate.R;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointBackward;
import com.google.android.material.datepicker.MaterialDatePicker;

import java.util.Calendar;
import java.util.TimeZone;

/** Работа с датами и календарём выбора диапазона на экране графиков. */
final class HistoryDateHelper {

    private HistoryDateHelper() {}

    static MaterialDatePicker<Pair<Long, Long>> buildRangePicker(long customStart, long customEnd) {
        CalendarConstraints constraints = new CalendarConstraints.Builder()
                .setEnd(MaterialDatePicker.todayInUtcMilliseconds())
                .setValidator(DateValidatorPointBackward.now())
                .build();

        MaterialDatePicker.Builder<Pair<Long, Long>> builder =
                MaterialDatePicker.Builder.dateRangePicker()
                        .setTheme(R.style.Theme_RoomClimate_HistoryCalendar)
                        .setTitleText("Выберите начало и конец периода")
                        .setPositiveButtonText("Показать")
                        .setNegativeButtonText("Отмена")
                        .setCalendarConstraints(constraints);

        if (customEnd > customStart) {
            builder.setSelection(new Pair<>(
                    calendarDay(customStart),
                    calendarDay(customEnd - 1)
            ));
        }

        return builder.build();
    }

    static long localDay(long utcDay, boolean nextDay) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utc.setTimeInMillis(utcDay);

        Calendar local = Calendar.getInstance();
        local.clear();
        local.set(
                utc.get(Calendar.YEAR),
                utc.get(Calendar.MONTH),
                utc.get(Calendar.DAY_OF_MONTH)
        );
        if (nextDay) {
            local.add(Calendar.DAY_OF_MONTH, 1);
        }
        return local.getTimeInMillis();
    }

    static long calendarDay(long localTime) {
        Calendar local = Calendar.getInstance();
        local.setTimeInMillis(localTime);

        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utc.clear();
        utc.set(
                local.get(Calendar.YEAR),
                local.get(Calendar.MONTH),
                local.get(Calendar.DAY_OF_MONTH)
        );
        return utc.getTimeInMillis();
    }
}