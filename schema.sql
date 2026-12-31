CREATE TABLE users(id INTEGER PRIMARY KEY,userid TEXT UNIQUE,name TEXT,email TEXT,role TEXT,hash TEXT,salt TEXT,active INTEGER DEFAULT 1,fails INTEGER DEFAULT 0,locked INTEGER DEFAULT 0,code TEXT,code_exp INTEGER DEFAULT 0,tries INTEGER DEFAULT 0);
CREATE TABLE sessions(token TEXT PRIMARY KEY,uid INTEGER,exp INTEGER);
CREATE TABLE settings(k TEXT PRIMARY KEY,v TEXT);
CREATE TABLE outlets(id TEXT PRIMARY KEY,name TEXT,type TEXT,owner TEXT,contact TEXT,lat REAL,lng REAL,sells_milk INTEGER,milk TEXT,sells_dairy INTEGER,dairy TEXT,cooler INTEGER,changed_by TEXT,changed_at INTEGER,synced_at INTEGER);
CREATE INDEX o_sync ON outlets(synced_at,id);
CREATE TABLE visits(id TEXT PRIMARY KEY,outlet_id TEXT,uid INTEGER,lat REAL,lng REAL,at INTEGER,time_verified INTEGER,remarks TEXT,snapshot TEXT);
CREATE INDEX v_at ON visits(at);
INSERT INTO settings VALUES('radius','30'),
('types','["Tea Stall","Restaurant","Grocery Shop","Govt Institution","Loose Milk Shop","Parlour","Retail Agency","Distributor","Other"]'),
('brands','["Amul","Mother Dairy","Shreedhi","Sanchi","Pure Sure","Saurabh","Govind","Hanumantiya","Kota Fresh","Swastik","Sudha Amrit","Other"]');
