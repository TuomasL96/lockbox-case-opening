package com.lockboxcaseopening;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.events.SoundEffectPlayed;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.util.Text;

/** Holds only the presentation of an Oathplate alert, on the client thread. */
final class CollectionLogDelay
{
	// The native notification initializer, which starts the popup's opening timer.
	static final int NOTIFICATION_DISPLAY_INIT = 3343;
	// yama_unique_loot, the deeper cue for Oathplate and the soulflame horn.
	private static final int OATHPLATE_SOUND = 10224;
	private static final String TITLE = "Collection log";
	private static final String NEW_ITEM = "New item: ";
	private static final Map<Integer, String> OATHPLATE_NAMES = Map.of(
		ItemID.OATHPLATE_HELM, "Oathplate helm",
		ItemID.OATHPLATE_CHEST, "Oathplate chest",
		ItemID.OATHPLATE_LEGS, "Oathplate legs"
	);

	private static final int[] POPUP_PAINT = {
		InterfaceID.NotificationDisplay.BACKGROUND,
		InterfaceID.NotificationDisplay.FRAME,
		InterfaceID.NotificationDisplay.TITLE,
		InterfaceID.NotificationDisplay.TITLE_TEXT,
		InterfaceID.NotificationDisplay.MAIN,
		InterfaceID.NotificationDisplay.MAIN_TEXT,
	};

	private final Client client;
	private final UnboxController controller;
	private final LockboxCaseOpeningConfig config;
	private final Set<Widget> hidden = new HashSet<>();

	private ReelAnimation popupReel;
	private String popupText;
	private int popupColour;
	private boolean popupPaused;
	private ReelAnimation soundReel;
	private boolean replaying;

	@Inject
	CollectionLogDelay(Client client, UnboxController controller, LockboxCaseOpeningConfig config)
	{
		this.client = client;
		this.controller = controller;
		this.config = config;
	}

	void notificationStarted(long now)
	{
		// The native widget is reused for other collection, combat and league alerts.
		restoreWidgets();
		popupReel = null;
		popupPaused = false;
		ReelAnimation reel = controller.animation();
		if (!replaying && shouldHold(reel, now))
		{
			String main = client.getVarcStrValue(VarClientID.NOTIFICATION_MAIN);
			if (matchesPopup(client.getVarcStrValue(VarClientID.NOTIFICATION_TITLE), main, winnerId(reel)))
			{
				popupReel = reel;
				popupText = main;
				popupColour = client.getVarcIntValue(VarClientID.NOTIFICATION_COL);
			}
		}
	}

	void soundPlayed(SoundEffectPlayed event, long now)
	{
		ReelAnimation reel = controller.animation();
		if (!replaying && !event.isConsumed() && event.getSource() == null
			&& event.getSoundId() == OATHPLATE_SOUND && shouldHold(reel, now))
		{
			event.consume();
			soundReel = reel;
		}
	}

	void beforeRender(long now)
	{
		if (popupReel != null)
		{
			boolean samePopup = TITLE.equalsIgnoreCase(client.getVarcStrValue(VarClientID.NOTIFICATION_TITLE))
				&& Objects.equals(popupText, client.getVarcStrValue(VarClientID.NOTIFICATION_MAIN));
			if (samePopup && shouldHold(popupReel, now)
				&& matchesPopup(TITLE, popupText, winnerId(popupReel)))
			{
				pausePopup();
				hideWidgets();
			}
			else
			{
				releasePopup(samePopup);
			}
		}
		if (soundReel != null && !shouldHold(soundReel, now))
		{
			releaseSound();
		}
	}

	void reset()
	{
		restoreWidgets();
		popupReel = null;
		popupPaused = false;
		soundReel = null;
	}

	private void pausePopup()
	{
		Widget content = client.getWidget(InterfaceID.NotificationDisplay.CONTENT);
		if (!popupPaused && content != null)
		{
			// Stop the opening timer so Screenshot sees only the popup at reveal.
			content.setOnTimerListener((Object[]) null);
			popupPaused = true;
		}
	}

	private void hideWidgets()
	{
		for (int component : POPUP_PAINT)
		{
			Widget widget = client.getWidget(component);
			if (widget != null)
			{
				hide(widget);
				Widget[] children = widget.getDynamicChildren();
				if (children != null)
				{
					for (Widget child : children)
					{
						hide(child);
					}
				}
			}
		}
	}

	private void hide(Widget widget)
	{
		if (widget != null && !widget.isSelfHidden())
		{
			widget.setHidden(true);
			hidden.add(widget);
		}
	}

	private void restoreWidgets()
	{
		for (Widget widget : hidden)
		{
			widget.setHidden(false);
		}
		hidden.clear();
	}

	private void releasePopup(boolean samePopup)
	{
		boolean restart = samePopup && popupPaused;
		restoreWidgets();
		popupReel = null;
		popupPaused = false;
		if (restart && client.getWidget(InterfaceID.NotificationDisplay.CONTENT) != null)
		{
			replaying = true;
			try
			{
				client.runScript(NOTIFICATION_DISPLAY_INIT, TITLE, popupText, popupColour);
			}
			finally
			{
				replaying = false;
			}
		}
	}

	private void releaseSound()
	{
		soundReel = null;
		replaying = true;
		try
		{
			client.playSoundEffect(OATHPLATE_SOUND);
		}
		finally
		{
			replaying = false;
		}
	}

	private boolean shouldHold(ReelAnimation reel, long now)
	{
		return reel == controller.animation() && holds(reel, config.delayCollectionLog(), now);
	}

	static boolean holds(ReelAnimation reel, boolean enabled, long now)
	{
		return enabled && reel != null && reel.coverVisible(now)
			&& (!reel.hasWinner() || OATHPLATE_NAMES.containsKey(winnerId(reel)));
	}

	static boolean matchesPopup(String title, String main, int winnerId)
	{
		if (!TITLE.equalsIgnoreCase(title) || main == null)
		{
			return false;
		}
		String text = Text.removeTags(main).trim();
		if (winnerId == 0)
		{
			return OATHPLATE_NAMES.values().stream().anyMatch(name -> text.equalsIgnoreCase(NEW_ITEM + name));
		}
		String name = OATHPLATE_NAMES.get(winnerId);
		return name != null && text.equalsIgnoreCase(NEW_ITEM + name);
	}

	private static int winnerId(ReelAnimation reel)
	{
		Loot winner = reel.winner();
		return winner == null ? 0 : winner.getItemId();
	}
}
