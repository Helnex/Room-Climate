-- Шум в децибелах. Движение остаётся показателем 0 или 1, без подписи «да / нет».

INSERT OR IGNORE INTO metric_types(code, name, unit, position) VALUES
    ('noise', 'Шум', 'дБ', 6);

INSERT OR IGNORE INTO sensor_types(code, name, short_name, default_name, model, icon) VALUES
    ('noise', 'Шум', 'Шум', 'Шум', 'MAX4466', 'noise');

INSERT OR IGNORE INTO sensor_type_metrics(sensor_type, metric) VALUES
    ('noise', 'noise');

UPDATE metric_types SET name = 'Движение', unit = '' WHERE code = 'motion';
