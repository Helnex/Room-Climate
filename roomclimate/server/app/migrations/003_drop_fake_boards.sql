-- Убираем заранее заведённые платы и датчики. Дальше плата появляется,
-- только когда её нашли в сети и добавили в помещение, датчик — когда его
-- сообщила плата и его привязали в приложении.

DELETE FROM measurements WHERE sensor_id IN (
    SELECT id FROM sensors WHERE device_id IN ('pi-1', 'pi-2', 'pi-3')
);
DELETE FROM sensors WHERE device_id IN ('pi-1', 'pi-2', 'pi-3');
DELETE FROM settings WHERE device_id IN ('pi-1', 'pi-2', 'pi-3');
DELETE FROM device_members WHERE device_id IN ('pi-1', 'pi-2', 'pi-3');
DELETE FROM sensor_registry WHERE serial IN ('0142', '0143', '0144', '0145', '0146', '0147')
    OR device_id IN ('pi-1', 'pi-2', 'pi-3');
UPDATE devices SET room_id = NULL WHERE id IN ('pi-1', 'pi-2', 'pi-3');
DELETE FROM devices WHERE id IN ('pi-1', 'pi-2', 'pi-3');
