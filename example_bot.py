# Example aiogram 3 bot for HostBot.
# No need to type the token by hand: HostBot passes it in BOT_TOKEN.
import asyncio
import os
import platform

from aiogram import Bot, Dispatcher, F
from aiogram.filters import CommandStart
from aiogram.types import Message

dp = Dispatcher()


@dp.message(CommandStart())
async def start(message: Message):
    await message.answer(
        f"Hi! I'm running right on a phone with HostBot 📱\n"
        f"Python {platform.python_version()}"
    )


@dp.message(F.text)
async def echo(message: Message):
    await message.answer(message.text)


async def main():
    bot = Bot(os.environ["BOT_TOKEN"])
    print("Bot started")
    await dp.start_polling(bot)


if __name__ == "__main__":
    asyncio.run(main())
