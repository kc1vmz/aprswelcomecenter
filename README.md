# APRS Welcome Center (APRSWC)



APRS Welcome Center is an APRS-based messaging app that can provide timely information to other APRS-enabled operators in an area.

## Additional information

Check out the KC1VMZ YouTube channel (https://www.youtube.com/@KC1VMZ-hamradio) for additional videos describing the features of APRS Welcome Center.

Join the Groups.IO conversation at https://groups.io/g/aprswelcomecenter 

Check out all the other fun open source projects at https://www.kc1vmz.com 


## Terminology



A Welcome Center is a callsign (real or tactical) that will be used for communicating with other APRS stations within the Regions you define.



A Region is a rectangular, circular, or polygonal area monitored by a Welcome Center.



A Communication Plan is the set of Communication Policies used to govern communication of information by a Welcome Center.



A Communication Policy defines what information is sent and when, such as when stations enter or leave the Welcome Center's regions.



A Station is an APRS-enabled device that has identified itself to APRSWC.





## Main Screen



The main web page has a header, followed by two columns - the list of Welcome Centers created and list of Stations heard.





### Header



The header contains multiple buttons:

- New Welcome Center

- Communication Settings (radio beacon icon)

- Applicaton Configuration (gear icon)

- Light / Dark Mode toggle (sun or moon icon)

- About (information icon)



#### New Welcome Center



To create a new Welcome Center, press the New Welcome Center button.



You will be asked for information specific to the Welcome Center.  The callsign (including -SSID) must be unique as it will be used for APRS communication.



Once created, you may specify regions and communication plans.  You may also see the weather reports it has collected from weather stations in its regions, the stations within its regions, and the messages sent by the welcome center.


### Communications Configuration


APRS Welcome Center must be configured to access APRS-related information, whether it be via radio with KISS, or via internet from an APRS-IS server.

Press the Communication Configuration button in the top right corner (radio antenna icon) to configure your APRS information access.



#### Communication instances

Use **Add connection** to configure an APRS-IS, KISS TCP, KISS Serial, TNC2 TCP, TNC2 Serial, Kenwood Serial or NDJSON connection. You can run multiple connections of each type. Each connection has its own settings; its displayed label is derived from the endpoint or serial device.

New connections default to **Active**. **Pause** disconnects a connection; **Resume** starts it again. Saving an edit stops the previous worker before starting its replacement. Deleting a connection stops it and preserves received packet history. Changes take effect after saving, without restarting the application. 

The list shows the desired state and current connection health separately. Active connections retry connection failures with a delay. Use **Refresh status** to update the health display. Two active serial connections cannot share a device; duplicate TCP endpoints produce a warning. An empty passcode while editing retains the existing passcode. Passcodes are not returned by the API or displayed in the list.

Each KISS and TNC2 connection has its own digipeater path and each serial connection has its own baud rate and optional initialization commands.

Directed messages use their explicit communication instance, or the destination station's most recently received packet when no instance is specified. Unavailable routes and full outgoing queues drop messages. Object beacons and bulletins go to all active, connected instances. A sent timestamp means the transport write completed; it does not imply an APRS acknowledgement.


##### NDJSON (APRS JSON Server)

Choose **NDJSON**, enter the packet API server URL, and press **Discover feeds**. Select one source connection for both reception and transmission, and enter its server-issued transmission key. Enable transmission and grant the key access to that source in APRS JSON Server. The combined feed is not offered. The outgoing digipeater path is optional; the server controls transmission spacing.

Use HTTPS with a certificate trusted by Java. HTTP is permitted only for `localhost`, `127.0.0.1`, or `::1`. Enter the server origin, for example `https://radio.example.org:8181`, without a path or credentials. Keys are required, saved using the same database credential-storage approach as APRS-IS passcodes, and excluded from API responses and logs. A blank key during editing retains the existing value.

An open receive stream does not guarantee transmission availability. The instance shows **TX unavailable** if the upstream source is disconnected, TX is disabled, or the key cannot be authenticated. Source-specific key permissions are checked on submission: the reference server has no non-transmitting permission-check endpoint.

Only live reception events enter normal processing. After reconnect, recovered events at or below the server's initial sequence boundary are recorded as **RP — Recovered (log only)** when packet logging is enabled. They never update positions, activity or last-heard routes, execute commands, process ACKs, or trigger region notifications. Reception gaps are reported; missing packets are not synthesized.

Transmission requests are journaled before submission. A queued result does not start the APRS ACK timer; a server **sent** result does. Lost HTTP responses are reconciled by checking the original request ID. Confirmed APRS retries use a new request ID. If the server has lost the result (including after a server restart), or no result can be confirmed within ten minutes, the delivery is reported as uncertain and is not automatically retransmitted. Rejected and failed transmissions are also reported. A server write does not prove reception by the destination radio.

The journal stores packet fingerprints rather than packet content and retains terminal results for 30 days. It survives local application restarts; the server's result history does not survive server restarts. Packet history retains the normal logging and retention settings.

##### Kenwood Serial limitations

The Kenwood native serial implementation can hear packets from any station, but will only transmit packets as a single station - the MYCALL setting in the Communication Instance setup dialog.  

While beaconing objects works correctly, any messages or bulletins would be sourced from the MYCALL callsign, not one of the welcome center or points of interest callsigns.  This can lead to confusion unless the MYCALL is set to the Welcome Center callsign, and the application only supports a single welcome center. Otherwise messages sent by a welcome center callsign will always look like it came from the MYCALL callsign.


#### Packet list


In **Communication Settings > Packet Logging**, enable or disable raw packet history. Logging defaults to off, and changes take effect immediately. Existing history remains until deleted or expired. Callsign, connection, and last-heard metadata are maintained separately so routing and station activity continue when logging is off.

Pressing this button shows received (RX) and sent (TX) APRS packets. Use the direction selector to show All, Received, Sent, or Recovered (log only) packets. Each entry includes its time and communication instance; CSV exports include these fields and direction.

You can delete all packet history from this dialog. TX records are created after a successful write to the server or TNC, including each message retry and each connection used for a bulletin or object beacon. They do not confirm reception by the destination. Login and initialization commands are excluded, and packets containing shriek `!x!` in their payload are not saved. Outgoing history does not update station activity or influence message routing.



#### Stations


The Application Configuration also allow you to delete all heard stations. To delete all heard stations, press the "Delete Stations" button.


#### Ignored Stations


The Application Configuration also allow you to ignore packets from stations by callsign.  Those callsigns can also opt-out of messages and will show up in the list of ignored stations.



### Application Configuration


There are several application-side settings that can be configured


#### Packet and position retention

Set **Retain packets and positions for (days)** to a whole number greater than zero (default: 1). A dedicated background worker deletes packets received or sent and positions created before the current date/time minus this number of days, once after startup and then every 24 hours. It reads the current setting each run, so changes require no restart. Stations and messages have separate retention periods. Packet-based last-heard times and automatic message routing are no longer available for stations whose packets have all expired.

#### Station and message retention

**Retain inactive stations for (days)** defaults to 10. Stations expire when their saved last-activity timestamp is older than the current time minus this period. Packet reception updates this timestamp, which survives packet cleanup. Station deletion removes its remaining position reports; packets and messages follow their own retention settings.

**Retain messages for (days)** defaults to 10. Messages expire based on sent time, or creation time when unsent. Both settings require positive whole numbers. A dedicated worker runs after startup and every 24 hours, reading the current configuration each run. Existing stations use available packet/position history for their initial activity timestamp; those without history, and unsent messages without an age, start aging from the upgrade.


#### Map tile URL


By default, map tile information is retrieved from the specified URL.  If you wish to use another OSM-compliant tile server, specify the full tile URL pattern here.


#### TinyTopics URL


TinyTopics is an internet-based content provider capable of providing tiny content for messaging.  Whether fun or informative, this information can be sent in messages and bulletins generated by the welcome center's communication plan.


By default, TinyTopics information is retrieved from the specified URL.  If you wish to use another TinyTopics-compliant tile server, specify the full TinyTopics URL pattern here.




### About



The About dialog provides information about APRS Welcome Center including its version, copyright and license information.







## Welcome Centers



Each welcome center is listed on the left side of the main page.  The entry includes the callsign and name of the welcome center, as well as its current state (Open or Closed).



### Open / Close



Can set the state of the Welcome Center.  Closed Welcome Centers will not send messages nor respond to commands.



### Details



The details of the welcome center can be shown and modified here.



### Regions



The set of welcome regions assigned to the welcome center are listed here.  You may add, edit, or delete regions.

Regions can be defined knowing the shape and coordinates, or use the map to establish the region visually.



### Communications Plan



The set of communication policies in effect for the welcome center are listed here. You may add, edit, or delete communication policies.

Each comunication policy establishes what information is provided to an APRS device in a welcome center region, whether on entry or exit to the region.

Different types of information can be provided automatically.

Messages and bulletins can be sent according to policies you set, based on station request, entering and exiting a welcome center region, scheduled, or shriek codes found in status or position packets.

#### TinyTopics content

Policies can use **Text** or **TinyTopics** content. Configure the TinyTopics server URL in Application Settings, then select a topic and enter its optional parameter values in the policy editor. Blank parameters are saved but omitted from requests so TinyTopics can apply its defaults. Automatically generated categories retain their existing behavior and disable these content controls.

If the topic server is unavailable, the selector displays **No topics available** and existing topic IDs and parameter values remain intact. Topics removed from the server and parameters no longer declared are identified in the editor; clearing an obsolete parameter value omits it from requests.


There are several topics available by default with TinyTopics and they are listed below.


##### NWS Alerts

Receive a condensed briefing of local alerts from the National Weather Service in USA.

This topic requires three parameters:

x   - longitude

y   - latitude

wfo - identifier of the weather forcast office to be queried.  See https://api.weather.gov for latest values.

Known wfo values:

AKQ, ALY, BGM, BOX, BTV, BUF, CAE, CAR, CHS, CLE, CTP, GSP, GYX, ILM, ILN, LWX, MHX, OKX, PBZ, PHI, RAH, RLX, RNK, ABQ, AMA, BMX, BRO, CRP, EPZ, EWX, FFC, FWD, HGX, HUN, JAN, JAX, KEY, LCH, LIX, LUB, LZK, MAF, MEG, MFL, MLB, MOB, MRX, OHX, OUN, SHV, SJT, SJU, TAE, TBW, TSA, ABR, APX, ARX, BIS, BOU, CYS, DDC, DLH, DMX, DTX, DVN, EAX, FGF, FSD, GID, GJT, GLD, GRB, GRR, ICT, ILX, IND, IWX, JKL, LBF, LMK, LOT, LSX, MKX, MPX, MQT, OAX, PAH, PUB, RIW, SGF, TOP, UNR, BOI, BYZ, EKA, FGZ, GGW, HNX, LKN, LOX, MFR, MSO, MTR, OTX, PDT, PIH, PQR, PSR, REV, SEW, SGX, SLC, STO, TFX, TWC, VEF, AER, AFC, AFG, AJK, ALU, GUM, HPA, HFO, PPG, PQE, PQW, STU, NH1, NH2, ONA, ONP


##### NWS Forecasts

Receive a condensed briefing of local weather forecasts from the National Weather Service in USA.

This topic requires three parameters:

x   - longitude

y   - latitude

wfo - identifier of the weather forcast office to be queried.  See https://api.weather.gov for latest values.

Known wfo values:

AKQ, ALY, BGM, BOX, BTV, BUF, CAE, CAR, CHS, CLE, CTP, GSP, GYX, ILM, ILN, LWX, MHX, OKX, PBZ, PHI, RAH, RLX, RNK, ABQ, AMA, BMX, BRO, CRP, EPZ, EWX, FFC, FWD, HGX, HUN, JAN, JAX, KEY, LCH, LIX, LUB, LZK, MAF, MEG, MFL, MLB, MOB, MRX, OHX, OUN, SHV, SJT, SJU, TAE, TBW, TSA, ABR, APX, ARX, BIS, BOU, CYS, DDC, DLH, DMX, DTX, DVN, EAX, FGF, FSD, GID, GJT, GLD, GRB, GRR, ICT, ILX, IND, IWX, JKL, LBF, LMK, LOT, LSX, MKX, MPX, MQT, OAX, PAH, PUB, RIW, SGF, TOP, UNR, BOI, BYZ, EKA, FGZ, GGW, HNX, LKN, LOX, MFR, MSO, MTR, OTX, PDT, PIH, PQR, PSR, REV, SEW, SGX, SLC, STO, TFX, TWC, VEF, AER, AFC, AFG, AJK, ALU, GUM, HPA, HFO, PPG, PQE, PQW, STU, NH1, NH2, ONA, ONP



##### Sunrise-Sunset

Receive the times for sunrise and sunset at a specific location.

This topic requires two parameters:

x   - longitude

y   - latitude



##### Magic-8-Ball

Not sure what the future holds?  Ask the Magic 8 Ball for classic responses.

This topic has no additional parameters.


##### Fortune

Get your fortune cookie without the MSG!

This topic has no additional parameters.


##### Additional content

Each TinyTopic server can add its own content and make it available to all users.



### Weather


APRS weather station reports in the welcome station areas are collected and averaged, and then made available to stations.



### Stations


The set of stations found within the regions of a welcome center are listed or mapped here.



### Messages


The set of messages sent by a welcome center to APRS devices are found here.



## Stations


The list of heard stations are shown in a column to the right in the main UI page.

Each entry only shows its callsign.

You may click on the "Details" button for more information about the station.



### Sorting and filtering stations



Use **Sort & filter** beside the Stations heading to sort by callsign (A-Z) or last heard (newest first). Filter to All, the last hour, or the last 3, 6, 24, or 48 hours. Apply refreshes the list, and your browser remembers the selected options.



Last heard is the latest received time in reception metadata or available RX packet history, displayed in your browser's local time. Stations without reception history appear under All with an Unknown time. Deleting raw packet history does not clear separately maintained reception metadata.



### Station Details



The station details include the callsign, the list of welcome centers that the callsign is positioned.

You can also see all of the messages sent to this callsign by APRS Welcome Center and all the position packets heard.

This station can also be added to the "Ignore Station" list.

The station can also be deleted, but will be readed if heard again and not being ignored.





## Station actions



An APRS-enabled station is capable of performing or triggering several activities with APRS Welcome Center.



### Entering a Welcome Center region



If an APRS-enabled station is moving and enters a Welcome Center region, the Communication Plan for the Welcome Center will define what messages will be sent to it.



### Exiting a Welcome Center region



If an APRS-enabled station is moving and exits a Welcome Center region, the Communication Plan for the Welcome Center will define what messages will be sent to it.



### Station-initiated commands



Any station knowing the callsign of a Welcome Center can send it messages for more information.

Usually the Welcome Center Communication Plan will have a welcome message sent to a station entering the Welcome Center's region, so the station would then know the callsign.


### Shriek-initiated commands



Any station whose position or status packet includes a "shriek" - a short code surrounded by exclamation points - can have a message sent to it once a day.


### Scheduled bulletins



A communication policy can be created to send a bulletin on "BLN1" on an hourly or daily basis, or once on a specific date and time.


#### Help



Sending the message "HELP" to the welcome center's callsign will trigger the welcome center to respond with a help message on what commands are available.



#### Info



Sending the message "INFO" to the welcome center's callsign will trigger the welcome center to respond with information about the welcome center.



#### Stop



Sending the message "STOP" to the welcome center's callsign will trigger the welcome center to add the sender's callsign to the Ignored Stations list.



#### Start



Sending the message "START" to the welcome center's callsign will trigger the welcome center to remove the sender's callsign from the Ignored Stations list.



#### Weather



Sending the message "WEATHER" to the welcome center's callsign will trigger the welcome center to respond with a weather summary message.



#### Others



Sending the message "OTHERS" to the welcome center's callsign will trigger the welcome center to respond with callsigns of other stations within the regions of the welcome center.



#### Comm



Sending the message "COMM" to the welcome center's callsign will trigger the welcome center to respond with information about local commercial radio, as defined in the Communication Plan.



#### Voice



Sending the message "VOICE" to the welcome center's callsign will trigger the welcome center to respond with information about local amateur radio voice infrastructure, as defined in the Communication Plan.



#### Clubs



Sending the message "CLUBS" to the welcome center's callsign will trigger the welcome center to respond with information about local amateur radio clubs, as defined in the Communication Plan.



#### Events



Sending the message "EVENTS" to the welcome center's callsign will trigger the welcome center to respond with information about local events, as defined in the Communication Plan.



#### Warnings



Sending the message "WARNINGS" to the welcome center's callsign will trigger the welcome center to respond with information about local warnings, as defined in the Communication Plan.



## Welcome Center communication methods

The Welcome Center editor can use **All communication methods** (the default, including future connections) or **Selected communication methods**. Paused connections remain selectable. An empty selection means the center will not communicate; deleting its last selected connection leaves that selection empty.

Welcome Center and POI beacons and bulletins use the eligible active, connected methods. Command replies and automatic entry/exit messages use their incoming packet's connection, provided it is eligible. Directed messages without an assigned route use the recipient's most recent eligible packet history. Missing or unavailable routes are dropped.

Packets and positions are still stored globally. Commands received on excluded methods are ignored without acknowledgment, and excluded methods cannot trigger automatic entry/exit messages. Selection is checked again before queued transmissions are written. Changing a selection does not restart connection threads or withdraw objects from removed connections. Newly added routes receive immediate live beacons for open centers and available POIs, subject to connection availability.

The communication method editor has an **Object beacon interval (minutes)** setting for periodic Welcome Center and Point of Interest beacons. It defaults to 10 minutes per method. Set it to 0 to disable periodic beacons on that connection. Changes such as opening or closing a center or disabling a Point of Interest still queue beacons on eligible routes.

## Points of Interest

Use **Points of Interest** on a Welcome Center card to create, edit, or delete its points of interest. Enter coordinates in APRS notation or decimal degrees, or choose a location on the map. Points of Interest may be outside the center's regions.

Names can contain 1–9 letters or digits, use a callsign format such as `CMARA-LR`, or use a frequency format such as `146.52-ab`. The total limit is nine characters. Callsign-style and alphanumeric names are stored uppercase. Each name must be unique, ignoring case, across all local Points of Interest and Welcome Center object names. Descriptions allow up to 40 printable ASCII characters. Supply a one-character APRS symbol code and a symbol table ID (`/`, `\`, or a letter/digit overlay).

Points of Interest transmit using their Welcome Center's callsign. Welcome Center callsigns can have a one- or two-character alphanumeric SSID within the nine-character total limit. APRS-IS and TNC2 text connections can carry callsigns such as `CMARA-23` and `CMARA-LR`. KISS and Kenwood routes are skipped for callsigns outside the AX.25 format. The Welcome Center editor lists those routes.

**Make temporarily unavailable** marks the APRS object DOWN. A closed Welcome Center also makes its Points of Interest DOWN. Reopening preserves each Point of Interest's temporary-unavailability setting.

## Installation



APRS Welcome Center does not require an installation, but installation scripts are provided in GitHub to easily download and configure it to run on Linux and Windows.  


APRS Welcome Center may also be installed and configured using the apt install command using a downloaded .deb file or from a public repository.        mm


See aprswc_installer.bat for Microsoft Windows and aprswc_installer.sh for Linux.  Both are located included in each release, and are located in source in .\installers\windows and ./installers/linux.


To install on Linux, make aprswc_installer.sh executable (chmod +x aprswc_installer.sh) and run it  (./aprswc_installer.sh).  Answer the questions or take the defaults.  By default, the APRS Welcome Center will be installed as a service in your HOME directory tree, started, and available at http://localhost:8080 .


### Upgrade


On Linux, fetching the aprswc_installer.sh script file for the version you want and running it will detect if an upgrade will be performed.  The upgrade will install and run everything in the same locations as the previous installation.


## Debian package

Build the downloadable installer from Windows Command Prompt with `mvn -Pdeb clean verify`. The package is written to `target/aprs-welcome-center-<version>.deb`. No PowerShell, Docker, WSL, or native Debian build tools are needed. See [Debian packaging instructions](installers/apt-debian/README.md) for installation, configuration, upgrades, data retention, and Linux validation requirements.


## Run



```shell

java -jar aprs-welcome-center-1.0.2.jar

```



Open `http://localhost:8080`. By default, the database is created below `./data`.


## Miscellaneous Topics


### Polygon regions

Choose **Polygon** in the region editor, then **Draw Polygon**. Click each vertex on the map and click the orange starting marker (or **Finish boundary**) to close the boundary. Closing the boundary does not save it; use **Create Region** or **Save Changes** to persist it.

While drawing, **Undo point** removes the last vertex and **Cancel drawing** restores the previous boundary. After closing, drag vertices to adjust them, click faded midpoint handles to insert vertices, and right-click a vertex to delete it. Keyboard users can focus a vertex and press Delete or Backspace to remove it. Clearing a polygon requires drawing a new boundary before saving.

Polygons support 3 to 1000 distinct vertices and may be concave. Holes, crossing or overlapping edges, zero-area boundaries, and date-line crossings are unsupported. Latitude must be within approximately 85.05112878 degrees north or south, longitude within -180 to 180 degrees, and the total longitude span must be less than 180 degrees.

Vertices retain decimal-degree precision. Straight edges and containment use the map's Web Mercator plane; edges and vertices count as inside. Existing circle and rectangle regions and the observed-position entry/exit rules are unchanged. There is no inferred crossing between position reports.

The region API accepts an ordered `vertices` array for `POLYGON`, with numeric `latitude` and `longitude` properties. Do not repeat the first vertex at the end. The server validates the complete boundary and returns a validation message for invalid input. Liquibase migration 011 adds the ordered vertex table without converting existing regions.


#### Importing a shapefile boundary

In Create Region or View / Edit Region, select **Import Coordinates** and choose either a ZIP or a folder containing the shapefile companion files. Include matching `.shp`, `.shx`, `.dbf`, and `.prj` files; `.cpg` is recommended for attribute encoding. Nested folders are supported, and matching basenames in different folders remain separate layers.

Choose a layer and the attribute to display as the feature name, then search its attributes. For the Massachusetts town survey collection, choose `TOWNSSURVEY_POLYM`, use `TOWN` as the name field, and search for Acton. Select the feature to transform and validate its full boundary and preview it on the map. **Use boundary** loads the polygon into the editor and suggests a name if the name field is blank. Review or edit it, then use the existing Create Region or Save Changes action. Cancelling import leaves the current drawing unchanged.

The importer reads ordinary 2D Polygon shapefiles and dBASE III text/numeric attributes. It uses Apache SIS to interpret the `.prj` and convert source coordinates to WGS84; it does not use JTS. Missing or unsupported projections are reported rather than guessed. Other shape types, holes, multipart features, and boundaries over 1000 vertices remain listed with an explanation but cannot be used. No automatic simplification occurs. Features must also pass the existing polygon validation after transformation. The preview limit is 100,000 source points per feature.

Uploads are held temporarily in memory, never extracted to user-supplied filesystem paths. Close the import dialog to release them; otherwise they expire after 15 minutes (cleanup runs each minute), or disappear when the application stops. Limits are 64 MiB uploaded, 128 MiB expanded ZIP data, 256 files/ZIP entries, 32 layers, 20,000 records and 500,000 attribute cells per layer. Two uploads may process concurrently and four completed imports may remain open. Parsing has a 30-second processing budget, and uploads have a two-minute timeout. No new database tables or region constructor changes are required for importing.

Common Shapefiles for the United States of America can be found at https://www.census.gov/cgi-bin/geo/shapefiles/index.php



### Raw packet history suppression

Packets containing exact lowercase `!x!` in the packet body are processed normally but excluded from raw packet history and packet CSV exports. Last-heard updates continue. Positions, weather reports, messages, and other derived records are still retained.


### Automatic station ignore

Packets containing exact uppercase `!WCI!` in the packet body are ignored by all welcome centers.



## REST API documentation

The running application provides Swagger UI at `/swagger-ui.html`, an OpenAPI JSON specification at `/v3/api-docs`, and YAML at `/v3/api-docs.yaml` (for example, `http://localhost:8080/swagger-ui.html`). Documentation is generated from the `/api/v1` controllers and request/response models; its version follows the application's configured version.

Swagger UI supports interactive requests. Its **Try it out** controls call the running application, so write operations change data and may send APRS traffic. The documentation uses the same server and access controls as the application.

To disable the documentation endpoints, set both `springdoc.api-docs.enabled=false` and `springdoc.swagger-ui.enabled=false` in application configuration.

