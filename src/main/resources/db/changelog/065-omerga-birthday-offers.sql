--liquibase formatted sql

--changeset manglora:070-omerga-birthday-offers context:@omerga-demo
-- Only the original demo rows pinned by 049. Append offers without reusing existing item IDs.
UPDATE decorator_profiles
SET profile_data = REPLACE(REPLACE(REPLACE(REPLACE(profile_data,
    '"fields":{',
    '"fields":{"partyBackdrop/Name":"Birthday lights and flower backdrop","partyBackdrop/Code":"BDAY01","partyBackdrop/Unit":"Per setup","partyBackdrop/Price":"5600","partyBackdrop/Venue":"Both","partyBackdrop/Setup hours":"2","partyBackdrop/lights/Qty":"8","partyBackdrop/panels/Qty":"2","partyBackdrop/panels/Mode":"Rental",'),
    '"Designs":["d0","d1","d2","d3","d4","d5"]',
    '"Designs":["d0","d1","d2","d3","d4","d5","partyBackdrop"],"partyBackdrop":["demo:peach"],"partyBackdrop/Event type":["Birthday"],"partyBackdrop/Items":["lights","panels"]'),
    '"Event type":["Wedding","Engagement","Haldi","Mehendi","Reception","Sangeet"]',
    '"Event type":["Wedding","Engagement","Haldi","Mehendi","Reception","Sangeet","Birthday"]'),
    '"services":["Wedding","Engagement","Haldi","Mehendi","Reception","Sangeet"]',
    '"services":["Wedding","Engagement","Haldi","Mehendi","Reception","Sangeet","Birthday"]'),
    version = version + 1
WHERE id = UUID '606af6f9-4858-5bf2-96c0-037b68738448' AND demo = TRUE AND version = 1
  AND CHAR_LENGTH(profile_data) = 8456
  AND profile_data LIKE '{"fields":{"Latitude":"17.852223","Longitude":"76.627207","Business name":"Rangoli Events · Demo",%'
  AND profile_data LIKE '%"City / village":"Omerga"%'
  AND profile_data LIKE '%"Designs":["d0","d1","d2","d3","d4","d5"]%';

-- Existing installations already have option links. Leave new installations unlinked
-- until the normal startup catalogue alignment creates their complete set of links.
INSERT INTO decorator_option_links (decorator_id, option_group, option_key)
SELECT d.id, 'Event type', 'birthday'
FROM decorator_profiles d
WHERE d.id = UUID '606af6f9-4858-5bf2-96c0-037b68738448' AND d.demo = TRUE AND d.version = 2
  AND d.profile_data LIKE '%"partyBackdrop/Event type":["Birthday"]%'
  AND EXISTS (SELECT 1 FROM decorator_option_links l WHERE l.decorator_id = d.id)
  AND NOT EXISTS (SELECT 1 FROM decorator_option_links l WHERE l.decorator_id = d.id
                  AND l.option_group = 'Event type' AND l.option_key = 'birthday');

UPDATE caterer_profiles
SET profile_data = REPLACE(REPLACE(profile_data,
    '"fields":{',
    '"fields":{"partyLunch/Name":"Party lunch","partyLunch/Meal":"Lunch","partyLunch/Unit":"Per plate","partyLunch/Price":"310","partyLunch/Mode":"Fixed","partyLunch/Serving":"Limited","partyLunch/Minimum guests":"50","partyLunch/Maximum guests":"1000",'
    || '"partyDinner/Name":"Party dinner","partyDinner/Meal":"Dinner","partyDinner/Unit":"Per plate","partyDinner/Price":"385","partyDinner/Mode":"Fixed","partyDinner/Serving":"Limited","partyDinner/Minimum guests":"50","partyDinner/Maximum guests":"1000",'),
    '"Plate packages":["p0","p1","p2","p3","p4"]',
    '"Plate packages":["p0","p1","p2","p3","p4","partyLunch","partyDinner"],'
    || '"partyLunch/Items":["d3","d5","d6","d7","d8","d9","d10"],"partyLunch/Diet":["Pure Vegetarian"],"partyLunch/Cuisine":["Maharashtrian"],"partyLunch/Included":["Serving staff","Buffet setup"],'
    || '"partyDinner/Items":["d3","d4","d5","d6","d7","d8","d11","d15"],"partyDinner/Diet":["Pure Vegetarian"],"partyDinner/Cuisine":["Maharashtrian"],"partyDinner/Included":["Serving staff","Buffet setup"]'),
    version = version + 1
WHERE id = UUID 'aaf2d829-d71e-5076-8788-1401cbb201cd' AND demo = TRUE AND version = 1
  AND CHAR_LENGTH(profile_data) = 7726
  AND profile_data LIKE '{"fields":{"Latitude":"17.851764","Longitude":"76.624275","Business name":"Sahyadri Kitchen · Demo",%'
  AND profile_data LIKE '%"City / village":"Omerga"%'
  AND profile_data LIKE '%"Plate packages":["p0","p1","p2","p3","p4"]%';
