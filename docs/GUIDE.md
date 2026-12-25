# HostBot setup guide

How to run your own Python Telegram bot on an Android phone, step by step.

- [Download HostBot.apk and hostbot.plugin](https://github.com/demoonmode/HostBot/releases/tag/v2.4)
- [Termux on F-Droid](https://f-droid.org/packages/com.termux/)
- [Termux on GitHub](https://github.com/termux/termux-app/releases/latest)
- [@BotFather — create a bot](https://t.me/BotFather)
- [FunDown channel](https://t.me/fundown)

## Set up Termux

<table>
<tr>
<td width="33%" valign="top"><b>1.</b> Open HostBot and tap “Set up Termux”.<br><br><img src="guide/01.jpg" width="260" alt="Step 1"></td>
<td width="33%" valign="top"><b>2.</b> 1: download Termux from F-Droid or GitHub (not Google Play), install it and open it once. 2: tap “Copy” to copy the command.<br><br><img src="guide/02.jpg" width="260" alt="Step 2"></td>
<td width="33%" valign="top"><b>3.</b> Tap “Open Termux”.<br><br><img src="guide/03.jpg" width="260" alt="Step 3"></td>
</tr>
<tr>
<td width="33%" valign="top"><b>4.</b> In Termux, long-press an empty spot and choose “Paste”.<br><br><img src="guide/04.jpg" width="260" alt="Step 4"></td>
<td width="33%" valign="top"><b>5.</b> The command is pasted. Press Enter and wait a few minutes.<br><br><img src="guide/05.jpg" width="260" alt="Step 5"></td>
<td width="33%" valign="top"><b>6.</b> When you see “Done! Go back to HostBot”, return to HostBot.<br><br><img src="guide/06.jpg" width="260" alt="Step 6"></td>
</tr>
<tr>
<td width="33%" valign="top"><b>7.</b> Tap “Allow”.<br><br><img src="guide/07.jpg" width="260" alt="Step 7"></td>
<td width="33%" valign="top"><b>8.</b> Let HostBot control Termux.<br><br><img src="guide/08.jpg" width="260" alt="Step 8"></td>
<td width="33%" valign="top"><b>9.</b> Tap “Allow for HostBot” so Android does not stop your bots.<br><br><img src="guide/09.jpg" width="260" alt="Step 9"></td>
</tr>
<tr>
<td width="33%" valign="top"><b>10.</b> Choose “No restrictions”. Do the same for Termux.<br><br><img src="guide/10.jpg" width="260" alt="Step 10"></td>
<td width="33%" valign="top"><b>11.</b> Settings → “Check Termux”: every item should be ticked.<br><br><img src="guide/11.jpg" width="260" alt="Step 11"></td>
</tr>
</table>

## Add your bot

<table>
<tr>
<td width="33%" valign="top"><b>12.</b> On the main screen tap “+”.<br><br><img src="guide/12.jpg" width="260" alt="Step 12"></td>
<td width="33%" valign="top"><b>13.</b> Open @BotFather and tap “Create a New Bot” (or pick an existing bot).<br><br><img src="guide/13.jpg" width="260" alt="Step 13"></td>
<td width="33%" valign="top"><b>14.</b> Copy the token with “Copy”. Never show it to anyone.<br><br><img src="guide/14.jpg" width="260" alt="Step 14"></td>
</tr>
<tr>
<td width="33%" valign="top"><b>15.</b> 1: paste the token. 2: tap “Add”.<br><br><img src="guide/15.jpg" width="260" alt="Step 15"></td>
<td width="33%" valign="top"><b>16.</b> Tap “Choose main .py” and pick your bot file.<br><br><img src="guide/16.jpg" width="260" alt="Step 16"></td>
<td width="33%" valign="top"><b>17.</b> On the “Overview” tab tap “Analyze bot”.<br><br><img src="guide/17.jpg" width="260" alt="Step 17"></td>
</tr>
<tr>
<td width="33%" valign="top"><b>18.</b> If libraries are missing, tap “Install all”.<br><br><img src="guide/18.jpg" width="260" alt="Step 18"></td>
<td width="33%" valign="top"><b>19.</b> Everything is installed.<br><br><img src="guide/19.jpg" width="260" alt="Step 19"></td>
<td width="33%" valign="top"><b>20.</b> Tap “Start”.<br><br><img src="guide/20.jpg" width="260" alt="Step 20"></td>
</tr>
<tr>
<td width="33%" valign="top"><b>21.</b> The bot is running: the “Log” tab shows its output.<br><br><img src="guide/21.jpg" width="260" alt="Step 21"></td>
<td width="33%" valign="top"><b>22.</b> Open your bot in Telegram and tap “Start”.<br><br><img src="guide/22.jpg" width="260" alt="Step 22"></td>
<td width="33%" valign="top"><b>23.</b> The bot answers from your phone. No plugin is needed for this.<br><br><img src="guide/23.jpg" width="260" alt="Step 23"></td>
</tr>
</table>

## exteraGram plugin (optional)

<table>
<tr>
<td width="33%" valign="top"><b>24.</b> HostBot → Settings. 1: turn on “HostBot plugin”. 2: copy the key.<br><br><img src="guide/24.jpg" width="260" alt="Step 24"></td>
<td width="33%" valign="top"><b>25.</b> Download hostbot.plugin, send it to Saved Messages and tap the file. 1: tick “Enable After Installation”. 2: tap “Install”. exteraGram warns about an unknown source: the plugin code is open, so you can read it.<br><br><img src="guide/25.jpg" width="260" alt="Step 25"></td>
<td width="33%" valign="top"><b>26.</b> 1: the plugin must be on. 2: open its settings (gear).<br><br><img src="guide/26.jpg" width="260" alt="Step 26"></td>
</tr>
<tr>
<td width="33%" valign="top"><b>27.</b> Tap “Key from HostBot”.<br><br><img src="guide/27.jpg" width="260" alt="Step 27"></td>
<td width="33%" valign="top"><b>28.</b> Paste the key and tap “Done”.<br><br><img src="guide/28.jpg" width="260" alt="Step 28"></td>
<td width="33%" valign="top"><b>29.</b> 1: your bots are listed; tap to start or stop. 2: “Check connection” tests the link.<br><br><img src="guide/29.jpg" width="260" alt="Step 29"></td>
</tr>
<tr>
<td width="33%" valign="top"><b>30.</b> Now the bot can be off. Just send it a message.<br><br><img src="guide/30.jpg" width="260" alt="Step 30"></td>
<td width="33%" valign="top"><b>31.</b> The plugin starts the bot for you.<br><br><img src="guide/31.jpg" width="260" alt="Step 31"></td>
<td width="33%" valign="top"><b>32.</b> The reply arrives in a few seconds. After a quiet period the bot stops by itself.<br><br><img src="guide/32.jpg" width="260" alt="Step 32"></td>
</tr>
</table>
