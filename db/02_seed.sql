\set ON_ERROR_STOP on
BEGIN;
SET LOCAL qor.actor = 'seed';
INSERT INTO products(sku,name,brand,price,stock,storage,color,display,chip,camera,os,image,source_url) VALUES
('QOR-0001','iPhone 16 Pro Max','Apple',679990,12,'256 GB','Desert Titanium','6.9″ OLED · 120 Hz','A18 Pro','48 MP','iOS','/img/iphone16promax.webp','https://support.apple.com/en-us/121032'),
('QOR-0002','iPhone 16 Pro','Apple',579990,8,'128 GB','Black Titanium','6.3″ OLED · 120 Hz','A18 Pro','48 MP','iOS','/img/phone-02.svg','https://support.apple.com/en-us/121031'),
('QOR-0003','iPhone 16 Plus','Apple',459990,15,'128 GB','Teal','6.7″ OLED','A18','48 MP','iOS','/img/phone-03.svg','https://support.apple.com/en-us/121030'),
('QOR-0004','iPhone 16','Apple',419990,24,'128 GB','Ultramarine','6.1″ OLED','A18','48 MP','iOS','/img/phone-04.svg','https://support.apple.com/en-us/121029'),
('QOR-0005','iPhone 15 Plus','Apple',379990,6,'128 GB','Pink','6.7″ OLED','A16 Bionic','48 MP','iOS','/img/phone-05.svg','https://support.apple.com/iphone'),
('QOR-0006','iPhone 15','Apple',329990,30,'128 GB','Blue','6.1″ OLED','A16 Bionic','48 MP','iOS','/img/phone-06.svg','https://support.apple.com/iphone'),
('QOR-0007','Galaxy S25 Ultra','Samsung',649990,10,'256 GB','Titanium Gray','6.9″ AMOLED · 120 Hz','Snapdragon 8 Elite for Galaxy','200 MP','Android','/img/phone-07.svg','https://www.samsung.com/us/support/answer/ANS10004600/'),
('QOR-0008','Galaxy S25+','Samsung',499990,14,'256 GB','Navy','6.7″ AMOLED · 120 Hz','Snapdragon 8 Elite for Galaxy','50 MP','Android','/img/phone-08.svg','https://www.samsung.com/us/support/answer/ANS10004600/'),
('QOR-0009','Galaxy S25','Samsung',399990,18,'128 GB','Mint','6.2″ AMOLED · 120 Hz','Snapdragon 8 Elite for Galaxy','50 MP','Android','/img/phone-09.svg','https://www.samsung.com/us/support/answer/ANS10004600/'),
('QOR-0010','Galaxy S25 FE','Samsung',329990,7,'128 GB','Navy','6.7″ AMOLED · 120 Hz','Exynos 2400','50 MP','Android','/img/phone-10.svg','https://www.samsung.com/uk/support/mobile-devices/what-are-the-features-of-the-galaxy-s25-fe/'),
('QOR-0011','Galaxy S24 FE','Samsung',269990,12,'128 GB','Graphite','6.7″ AMOLED · 120 Hz','Exynos 2400e','50 MP','Android','/img/phone-11.svg','https://www.samsung.com/kz_ru/support/mobile-devices/what-is-the-difference-between-galaxy-s25-fe-and-other-samsung-smartphone-models/'),
('QOR-0012','Galaxy A56 5G','Samsung',219990,25,'128 GB','Olive','6.7″ AMOLED · 120 Hz','Exynos 1580','50 MP','Android','/img/phone-12.svg','https://www.samsung.com/uk/support/mobile-devices/what-are-the-features-of-the-galaxy-a56-5g-a36-5g-and-a26-5g/'),
('QOR-0013','Galaxy A36 5G','Samsung',169990,32,'128 GB','Lavender','6.7″ AMOLED · 120 Hz','Snapdragon 6 Gen 3','50 MP','Android','/img/phone-13.svg','https://www.samsung.com/uk/support/mobile-devices/what-are-the-features-of-the-galaxy-a56-5g-a36-5g-and-a26-5g/'),
('QOR-0014','Galaxy A26 5G','Samsung',129990,40,'128 GB','Black','6.7″ AMOLED · 120 Hz','Exynos 1380','50 MP','Android','/img/phone-14.svg','https://www.samsung.com/uk/support/mobile-devices/what-are-the-features-of-the-galaxy-a56-5g-a36-5g-and-a26-5g/'),
('QOR-0015','Xiaomi 15 Ultra','Xiaomi',599990,5,'512 GB','Silver Chrome','6.73″ AMOLED · 120 Hz','Snapdragon 8 Elite','50 MP','HyperOS','/img/phone-15.svg','https://www.mi.com/global/product/xiaomi-15-ultra/specs/'),
('QOR-0016','Xiaomi 15','Xiaomi',399990,9,'256 GB','Green','6.36″ AMOLED · 120 Hz','Snapdragon 8 Elite','50 MP','HyperOS','/img/phone-16.svg','https://www.mi.com/global/product/xiaomi-15/specs/'),
('QOR-0017','Redmi Note 14 Pro 5G','Redmi',179990,20,'256 GB','Midnight Black','6.67″ AMOLED · 120 Hz','Dimensity 7300-Ultra','200 MP','HyperOS','/img/phone-17.svg','https://www.mi.com/global/product/redmi-note-14-pro-5g/specs/'),
('QOR-0018','Redmi Note 14','Redmi',99990,35,'128 GB','Ocean Blue','6.67″ AMOLED · 120 Hz','Helio G99-Ultra','108 MP','HyperOS','/img/phone-18.svg','https://www.mi.com/global/product/redmi-note-14/specs/'),
('QOR-0019','POCO X7 Pro','POCO',199990,16,'256 GB','Yellow','6.67″ AMOLED · 120 Hz','Dimensity 8400-Ultra','50 MP','HyperOS','/img/phone-19.svg','https://www.mi.com/global/product/poco-x7-pro/specs/'),
('QOR-0020','POCO X7','POCO',149990,4,'256 GB','Green','6.67″ AMOLED · 120 Hz','Dimensity 7300-Ultra','50 MP','HyperOS','/img/phone-20.svg','https://www.mi.com/global/product/poco-x7/specs/');
COMMIT;
