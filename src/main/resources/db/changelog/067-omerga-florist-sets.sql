--liquibase formatted sql

--changeset manglora:072-omerga-florist-sets context:@omerga-demo
-- Only the original pinned demo catalogues from 025 and 049. Both shops already offer
-- Welcome Garlands, the flowers and colours below, and the set unit. No new links are needed.
UPDATE florist_profiles
SET profile_data = REPLACE(REPLACE(profile_data,
    '"Last code":"11"',
    '"Last code":"12","entranceSet/Code":"FLR-0012","entranceSet/Type":"Welcome Garlands",' ||
    '"entranceSet/Name":"' || offer.title || '","entranceSet/Description":"' || offer.details || '",' ||
    '"entranceSet/Unit":"set","entranceSet/Minimum":"1","entranceSet/Price":"' || offer.price || '",' ||
    '"entranceSet/Stock":"3","entranceSet/Mode":"Fixed","entranceSet/Material":"Fresh","entranceSet/Status":"Available"'),
    '"Floral products":["r0","r1","r2","r3","r4","r5"]',
    '"Floral products":["r0","r1","r2","r3","r4","r5","entranceSet"],' ||
    '"entranceSet/Flowers":' || offer.flowers || ',"entranceSet/Colours":' || offer.colours),
    version = version + 1
FROM (VALUES
    (UUID '7e71175e-7dcf-5dd0-aa0e-848d3075ab0e', 5663, 'Aboli Veni · Demo',
     'Marigold entrance decoration set', 'One doorway with a marigold toran and eight hanging flower strings, including setup.',
     '2400', '["Marigold (Zendu)"]', '["Orange"]'),
    (UUID 'd80b5a29-2713-5fbb-86b7-eda418ef0944', 5643, 'Nishigandha Floral Arts · Demo',
     'Rose and jasmine entrance decoration set', 'One doorway with a rose toran, two side garlands and ten jasmine strings, including setup.',
     '3600', '["Rose (Gulab)","Jasmine (Mogra)"]', '["Red","White"]')
) AS offer(profile_id, original_length, shop, title, details, price, flowers, colours)
WHERE id = offer.profile_id AND demo = TRUE AND version = 1
  AND CHAR_LENGTH(profile_data) = offer.original_length
  AND profile_data LIKE '%"Business name":"' || offer.shop || '"%'
  AND profile_data LIKE '%"City / village":"Omerga"%'
  AND profile_data LIKE '%"Last code":"11"%'
  AND profile_data LIKE '%"Floral products":["r0","r1","r2","r3","r4","r5"]%'
  AND profile_data NOT LIKE '%"entranceSet%'
  AND profile_data NOT LIKE '%"FLR-0012"%';
